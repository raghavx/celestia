package com.celestia.agent.onboarding;

import java.util.Locale;
import java.util.Optional;

/**
 * Where a user stands in onboarding (SPEC-017 T007, data-model.md).
 *
 * <p><b>This enum is what turns an existing column into a closed set.</b>
 * {@code app_user.onboarding_state} has been {@code VARCHAR(32) NOT NULL DEFAULT
 * 'NEW'} since SPEC-008's first migration and nothing has ever read it — so no
 * migration and no backfill is needed, and {@code 'NEW'} is already the right
 * initial state.
 *
 * <p>The column stays a {@code VARCHAR} and the conversion happens at the store
 * boundary rather than on {@code AppUserEntity}, which is SPEC-008's and is not
 * reshaped by this feature.
 *
 * <p><b>Two properties are structural, not promised</b> (data-model.md): the state
 * advances only on a value that has passed validation, so every unparseable answer
 * is a self-loop; and the terminal states are the only ones with no next question,
 * so resuming an abandoned flow is a column read rather than a recovery procedure.
 */
public enum OnboardingState {

    /** Created on first contact. Nothing has been asked. */
    NEW,

    /** Consent asked, not yet answered. <b>No birth detail may exist here.</b> */
    AWAITING_CONSENT,

    /** Consent refused. Terminal until the user reopens it themselves (FR-007). */
    DECLINED,

    AWAITING_NAME,
    AWAITING_BIRTH_DATE,
    AWAITING_BIRTH_TIME,
    AWAITING_BIRTH_PLACE,

    /** Several candidate places offered; waiting for the user to pick one. */
    AWAITING_PLACE_CHOICE,

    /** Everything collected and read back; waiting for an explicit yes (FR-021). */
    AWAITING_CONFIRMATION,

    /** {@code birth_data} written and the chart computed. Terminal. */
    ONBOARDED,

    /** A correction in progress, for one named field (FR-025). */
    AWAITING_EDIT_VALUE,

    /** The correction read back; waiting for an explicit yes. */
    AWAITING_EDIT_CONFIRMATION,

    /**
     * A "forget me" request read back; waiting for an explicit yes
     * (Constitution VII).
     *
     * <p><b>Why an irreversible act gets a confirmation step.</b> Everything else
     * in this flow confirms before it <em>writes</em> (FR-021); a deletion is
     * worse than a write, because nothing can undo it. Together with
     * {@code ForgetRequestParser} matching the whole message rather than a
     * substring, it means an ordinary question like "will my husband forget me?"
     * cannot cost someone their chart.
     */
    AWAITING_DELETE_CONFIRMATION;

    /** Whether this user has a chart. */
    public boolean isComplete() {
        return this == ONBOARDED;
    }

    /** Whether the flow has nothing more to ask unprompted. */
    public boolean isTerminal() {
        return this == ONBOARDED || this == DECLINED;
    }

    /** Whether a correction or a deletion is in progress, rather than first-time collection. */
    public boolean isAfterCare() {
        return this == AWAITING_EDIT_VALUE
                || this == AWAITING_EDIT_CONFIRMATION
                || this == AWAITING_DELETE_CONFIRMATION;
    }

    /**
     * Whether a birth detail may be stored for a user in this state.
     *
     * <p><b>False before consent exists</b> (FR-006). The flow also achieves this
     * by not creating the draft row until consent is recorded, so this is the
     * second of two controls rather than the only one.
     */
    public boolean mayHoldBirthDetails() {
        return this != NEW && this != AWAITING_CONSENT && this != DECLINED;
    }

    /**
     * The state a stored column value names, or empty when the column holds
     * something this enum does not define.
     *
     * <p>Empty rather than throwing: an unrecognised value is an operational
     * problem for the caller to decide about, and a user must never be unable to
     * be served because a column holds a typo.
     */
    public static Optional<OnboardingState> of(String stored) {
        if (stored == null || stored.isBlank()) {
            return Optional.of(NEW);
        }
        try {
            return Optional.of(valueOf(stored.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }
}
