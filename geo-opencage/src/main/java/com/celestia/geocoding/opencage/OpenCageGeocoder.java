package com.celestia.geocoding.opencage;

import com.celestia.geo.place.CandidateRanking;
import com.celestia.geo.place.GeocodeResult;
import com.celestia.geo.place.Geocoder;
import com.celestia.geo.place.PlaceCandidate;
import com.celestia.geo.place.PlaceQuery;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP binding for SPEC-007's {@code Geocoder} port (SPEC-017 T048,
 * ADR-0013).
 *
 * <p><b>This is the adapter SPEC-007 FR-011 deferred to "its consumer".</b>
 * ADR-0013's consequences named that consumer as "SPEC-009 channel / SPEC-010
 * onboarding" — and SPEC-010 onboarding is SPEC-017, under the number it held
 * before the roadmap was re-ordered into stages. The work was assigned from the
 * start; the reference went stale in the renumbering, which is why three specs
 * shipped without it and why T041 ran against coordinates typed in by hand.
 *
 * <h2>Three obligations this class carries</h2>
 *
 * <p><b>Only the place text leaves the process</b> (FR-016c). No name, birth date,
 * birth time, phone number or user id is sent. A birth place is personal data and
 * the provider is a processor rather than part of the trust boundary, so the
 * disclosure is the smallest one that can answer the question — and a place name
 * detached from whose it is, is a far smaller thing than the inference provider
 * already receives.
 *
 * <p><b>A failure is never a "no match"</b> (FR-016e). HTTP 402 (the provider's
 * quota-exceeded status), a timeout and a transport error all raise
 * {@link LookupUnavailableException}; an empty result set returns an empty
 * candidate list, which is a different thing entirely. A system that conflated
 * them would tell a user their town does not exist when in fact nobody paid the
 * bill.
 *
 * <p><b>No provider type escapes.</b> {@link OpenCageResponse} is package-private
 * and the only types in this class's signature are {@code geo}'s own, which is
 * what makes swapping providers a dependency change rather than an edit
 * (FR-016b, Constitution IX).
 *
 * <h2>Provider facts, established 2026-11-30</h2>
 *
 * <ul>
 *   <li><b>Results may be stored indefinitely</b> — "you can store the results as
 *       long as you like", including after an account is cancelled. So
 *       {@code geocode_cache} having no expiry column is correct rather than a
 *       latent licence breach (FR-016f, research §8).
 *   <li>Free tier: <b>1 request/second, 2,500/day</b>. A sequential conversation
 *       cannot breach the rate by itself, and the durable cache means the daily
 *       cap binds on <em>distinct places</em> rather than on users.
 *   <li>Attribution is owed per the provider's credits page; OSM data is under
 *       ODbL and, per the OSMF guidance the provider cites, geocoding does not
 *       trigger ODbL share-alike.
 * </ul>
 */
public final class OpenCageGeocoder implements Geocoder {

    /** The provider's quota-exceeded status — a bill, not a missing town. */
    private static final int QUOTA_EXCEEDED = 402;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** What a candidate's {@code source} is tagged with, for the audit trail. */
    static final String SOURCE = "opencage";

    private final OpenCageProperties properties;
    private final RestClient restClient;

    public OpenCageGeocoder(OpenCageProperties properties) {
        this(properties, RestClient.builder().build());
    }

    /** For tests: the same adapter against a stub server. */
    public OpenCageGeocoder(OpenCageProperties properties, RestClient restClient) {
        this.properties = java.util.Objects.requireNonNull(properties, "properties");
        this.restClient = java.util.Objects.requireNonNull(restClient, "restClient");
    }

    /**
     * Raised when the lookup could not be performed at all.
     *
     * <p>Distinct from an empty result on purpose: the flow replies differently to
     * each, and an operator acts differently on each (FR-016e, FR-020).
     */
    public static final class LookupUnavailableException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public LookupUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }

        public LookupUnavailableException(String message) {
            super(message);
        }
    }

    @Override
    public GeocodeResult geocode(PlaceQuery query) {
        java.util.Objects.requireNonNull(query, "query");
        if (!properties.isConfigured()) {
            // Not a missing town: nobody configured a key. Reported as unavailable
            // so the user is told the truth and the draft is kept.
            throw new LookupUnavailableException("no geocoder API key is configured");
        }

        String body;
        try {
            body = restClient
                    .get()
                    .uri(properties.baseUrl(), uri -> uri
                            // The ONLY thing that leaves this process (FR-016c).
                            .queryParam("q", query.normalized())
                            .queryParam("key", properties.apiKey())
                            .queryParam("limit", properties.maxCandidates())
                            .queryParam("no_annotations", 1)
                            .build())
                    .retrieve()
                    .body(String.class);
        } catch (HttpStatusCodeException status) {
            throw new LookupUnavailableException(describe(status.getStatusCode()), status);
        } catch (ResourceAccessException unreachable) {
            // A timeout or a connection failure. Bounded by the configured
            // timeout, so this is a fast failure rather than a slow one.
            throw new LookupUnavailableException("the geocoder was unreachable or timed out", unreachable);
        }

        List<PlaceCandidate> raw = parse(body);
        // The ranking is geo's, not the provider's order (SPEC-007 FR-009).
        return new GeocodeResult(query, CandidateRanking.rank(query, raw));
    }

    private static String describe(HttpStatusCode code) {
        if (code.value() == QUOTA_EXCEEDED) {
            return "the geocoder quota is exhausted (HTTP 402)";
        }
        return "the geocoder returned HTTP " + code.value();
    }

    /**
     * Reads the provider's results into {@code geo}'s own value type.
     *
     * <p><b>An empty or absent results array is an empty list, not an exception</b>
     * (SPEC-007 FR-009): a place that does not exist is an answer.
     */
    private static List<PlaceCandidate> parse(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (RuntimeException malformed) {
            throw new LookupUnavailableException("the geocoder returned a response we could not read", malformed);
        }
        JsonNode results = root.path("results");
        if (!results.isArray()) {
            return List.of();
        }
        List<PlaceCandidate> out = new ArrayList<>();
        for (JsonNode result : results) {
            OpenCageResponse.Result parsed = OpenCageResponse.Result.from(result);
            if (parsed != null) {
                out.add(parsed.toCandidate(SOURCE));
            }
        }
        return out;
    }
}
