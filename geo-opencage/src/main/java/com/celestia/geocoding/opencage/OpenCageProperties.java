package com.celestia.geocoding.opencage;

import java.time.Duration;
import java.util.Objects;

/**
 * The adapter's configuration (SPEC-017 T004).
 *
 * <p><b>A plain record, not a {@code @ConfigurationProperties} type.</b> The
 * module uses Spring for its HTTP client — which the Technology Constraints permit
 * in an adapter module, and which {@code channel-whatsapp} already does — but its
 * configuration is a value the application constructs and passes in. That is what
 * lets {@code geo-opencage} be swapped for another provider's module without the
 * binding site changing (Constitution IX, FR-016b).
 *
 * @param baseUrl the provider's forward-geocoding endpoint
 * @param apiKey the key. <b>Blank is legal and means unconfigured</b>: a clone
 *     with no key must still build, start and run its tests, so the adapter
 *     reports itself unavailable rather than failing at startup (T005). ADR-0013:
 *     a key per environment, never committed
 * @param timeout the per-request bound. A lookup must never wait unbounded
 *     (FR-016e)
 * @param maxCandidates how many candidates to request and keep
 */
public record OpenCageProperties(String baseUrl, String apiKey, Duration timeout, int maxCandidates) {

    public OpenCageProperties {
        Objects.requireNonNull(baseUrl, "baseUrl");
        if (baseUrl.isBlank()) {
            throw new IllegalArgumentException("baseUrl must not be blank");
        }
        apiKey = apiKey == null ? "" : apiKey.trim();
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "timeout must be positive, got " + timeout + " — an unbounded lookup is not a bounded one (FR-016e)");
        }
        if (maxCandidates <= 0) {
            throw new IllegalArgumentException("maxCandidates must be positive, got " + maxCandidates);
        }
    }

    /**
     * Whether a key is configured at all. When false the adapter reports itself
     * unavailable; it does not guess, and it does not fail at startup.
     */
    public boolean isConfigured() {
        return !apiKey.isBlank();
    }
}
