package com.celestia.agent.onboarding;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Onboarding's configuration (SPEC-017 T003).
 *
 * <p><b>Validated at bind time</b>, for the reason {@code LlmProperties} gives: a
 * misconfiguration must fail at startup rather than on a stranger's first
 * message.
 *
 * @param maxPlaceCandidates how many places to offer when a name is ambiguous.
 *     <b>Capped at 9</b>, not 10: a WhatsApp interactive list carries at most ten
 *     rows across its sections and one of them has to be "none of these", or a
 *     user whose town is tenth has no way forward (contracts/inbound-content.md)
 * @param maxAgeYears the oldest plausible birth date, counted back from the
 *     reference date. Rejects a typo like {@code 1090} without rejecting anyone
 *     real (FR-011)
 */
@ConfigurationProperties("celestia.onboarding")
public record OnboardingProperties(int maxPlaceCandidates, int maxAgeYears) {

    /**
     * The channel's own limit is ten rows; one is reserved for "none of these",
     * so nine is the most that can be offered (research §9).
     */
    public static final int LIST_ROW_LIMIT = 9;

    public OnboardingProperties {
        if (maxPlaceCandidates <= 0 || maxPlaceCandidates > LIST_ROW_LIMIT) {
            throw new IllegalArgumentException("celestia.onboarding.max-place-candidates must be 1.."
                    + LIST_ROW_LIMIT + ", got " + maxPlaceCandidates
                    + " — the channel allows ten list rows and one is \"none of these\"");
        }
        if (maxAgeYears <= 0) {
            throw new IllegalArgumentException("celestia.onboarding.max-age-years must be positive, got " + maxAgeYears
                    + " — a non-positive bound would reject every real birth date");
        }
    }
}
