package com.celestia.geocoding.opencage;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.celestia.geo.place.GeocodeResult;
import com.celestia.geo.place.PlaceQuery;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The adapter against a stub server (SPEC-017 T043, T044).
 *
 * <p><b>No key and no network.</b> Everything here runs in the default build: the
 * response parsing, the three failure mappings FR-016e requires, and the one
 * assertion that is about privacy rather than behaviour — <b>what actually leaves
 * the process</b>.
 */
class OpenCageGeocoderTest {

    private static final String PATH = "/geocode/v1/json";

    private WireMockServer server;
    private OpenCageGeocoder geocoder;

    @BeforeEach
    void start() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        geocoder = new OpenCageGeocoder(properties("test-key"));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private OpenCageProperties properties(String key) {
        return new OpenCageProperties(server.baseUrl() + PATH, key, Duration.ofSeconds(2), 5);
    }

    private void respond(int status, String body) {
        server.stubFor(get(urlPathEqualTo(PATH))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body)));
    }

    private static String oneResult() {
        return """
            {"results":[{"formatted":"Pune, Maharashtra, India",
              "geometry":{"lat":18.5204,"lng":73.8567},
              "components":{"city":"Pune","state":"Maharashtra","country":"India"}}]}
            """;
    }

    // ---- parsing ---------------------------------------------------------

    @Test
    @DisplayName("a result becomes a ranked candidate with coordinates and a region")
    void parsesAResult() {
        respond(200, oneResult());

        GeocodeResult result = geocoder.geocode(PlaceQuery.of("Pune"));

        assertThat(result.candidates()).hasSize(1);
        var candidate = result.candidates().getFirst();
        assertThat(candidate.displayName()).isEqualTo("Pune, Maharashtra, India");
        assertThat(candidate.country()).isEqualTo("India");
        assertThat(candidate.adminRegion()).isEqualTo("Maharashtra");
        assertThat(candidate.latitude()).isEqualTo(18.5204);
        assertThat(candidate.longitude()).isEqualTo(73.8567);
        assertThat(candidate.source()).isEqualTo(OpenCageGeocoder.SOURCE);
        // Derived from the location, so a stored candidate stays resolvable: the
        // provider's own ids are not stable across requests.
        assertThat(candidate.id()).isEqualTo("opencage:18.52040,73.85670");
    }

    @Test
    @DisplayName("SPEC-007 FR-009: no match is an EMPTY LIST, not an exception")
    void emptyResultsAreNotAnError() {
        respond(200, "{\"results\":[]}");

        assertThat(geocoder.geocode(PlaceQuery.of("Somewhereville")).candidates()).isEmpty();
    }

    @Test
    @DisplayName("a result with no coordinates is skipped without losing the others")
    void unusableResultsAreSkipped() {
        respond(200, """
            {"results":[
              {"formatted":"No geometry here","components":{"country":"India"}},
              {"formatted":"Pune, Maharashtra, India","geometry":{"lat":18.5204,"lng":73.8567},
               "components":{"city":"Pune","state":"Maharashtra","country":"India"}}]}
            """);

        assertThat(geocoder.geocode(PlaceQuery.of("Pune")).candidates()).hasSize(1);
    }

    // ---- T043: the three failure mappings (FR-016e) ----------------------

    @Test
    @DisplayName("FR-016e: HTTP 402 is a BILL, not a missing town")
    void quotaExhaustedIsUnavailable() {
        respond(402, "{\"status\":{\"code\":402,\"message\":\"quota exceeded\"}}");

        assertThatThrownBy(() -> geocoder.geocode(PlaceQuery.of("Pune")))
                .isInstanceOf(OpenCageGeocoder.LookupUnavailableException.class)
                .hasMessageContaining("quota is exhausted");
    }

    @Test
    @DisplayName("FR-016e: a server error is unavailable, not a missing town")
    void serverErrorIsUnavailable() {
        respond(500, "nope");

        assertThatThrownBy(() -> geocoder.geocode(PlaceQuery.of("Pune")))
                .isInstanceOf(OpenCageGeocoder.LookupUnavailableException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    @DisplayName("FR-016e: a malformed response is unavailable rather than silently empty")
    void malformedResponseIsUnavailable() {
        respond(200, "{ this is not json");

        assertThatThrownBy(() -> geocoder.geocode(PlaceQuery.of("Pune")))
                .isInstanceOf(OpenCageGeocoder.LookupUnavailableException.class);
    }

    @Test
    @DisplayName("an unconfigured key is unavailable, and does NOT fail at startup")
    void noKeyIsUnavailableNotFatal() {
        OpenCageGeocoder unconfigured = new OpenCageGeocoder(properties(""));

        assertThatThrownBy(() -> unconfigured.geocode(PlaceQuery.of("Pune")))
                .isInstanceOf(OpenCageGeocoder.LookupUnavailableException.class)
                .hasMessageContaining("no geocoder API key");
        // Nothing was sent: an unconfigured adapter does not call anybody.
        assertThat(server.getAllServeEvents()).isEmpty();
    }

    // ---- T044: what leaves the process (FR-016c, SC-015) -----------------

    @Test
    @DisplayName("SC-015: ONLY the place text leaves the process — no name, date, time, phone or id")
    void onlyThePlaceTextIsSent() {
        respond(200, oneResult());

        geocoder.geocode(PlaceQuery.of("Pune"));

        List<LoggedRequest> sent = server.findAll(getRequestedFor(urlPathEqualTo(PATH)));
        assertThat(sent).hasSize(1);
        String url = sent.getFirst().getUrl();

        // Asserted on what was SENT, not on what was intended. The query is the
        // NORMALISED form, which is also the cache key — so a cache hit and a
        // provider call are always about the same string.
        assertThat(url).contains("q=" + PlaceQuery.of("Pune").normalized());
        // The provider is a processor, not part of the trust boundary. These are
        // the things that must never reach it.
        assertThat(url)
                .doesNotContain("Raghvendra")
                .doesNotContain("1990")
                .doesNotContain("04:30")
                .doesNotContain("+9190")
                .doesNotContain("userId")
                .doesNotContain("user_id");
        // No body at all on a GET, so nothing can hide there either.
        assertThat(sent.getFirst().getBodyAsString()).isEmpty();
    }

    @Test
    @DisplayName("the normalised query is what is sent, so the cache key and the request agree")
    void theNormalisedQueryIsSent() {
        respond(200, oneResult());

        PlaceQuery query = PlaceQuery.of("  PUNE  ");
        geocoder.geocode(query);

        String url = server.findAll(getRequestedFor(urlPathEqualTo(PATH))).getFirst().getUrl();
        assertThat(url).contains("q=" + query.normalized());
    }
}
