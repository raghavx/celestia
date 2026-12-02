package com.celestia.agent.onboarding;

/**
 * One message, as the flow needs to see it (SPEC-017).
 *
 * <p>Two shapes, because the flow must tell them apart: free text is an answer to
 * parse, while a selection is a row the user tapped in a list we sent and resolves
 * against what was offered rather than being parsed at all (FR-019).
 *
 * <p><b>Why this exists rather than passing the channel's own type.</b> Keeping
 * {@code MessageContent} out of {@link OnboardingFlow}'s signature means the flow
 * can be tested without constructing a WhatsApp payload, and a second channel
 * would translate into this rather than the flow learning about it.
 */
public sealed interface OnboardingInput {

    /** Free text: an answer to be parsed. */
    record Text(String body) implements OnboardingInput {
        public Text {
            java.util.Objects.requireNonNull(body, "body");
        }
    }

    /**
     * A row the user tapped. {@code id} is the {@code ListRow} id we sent, so it
     * resolves against the candidates the draft recorded (FR-017).
     */
    record Selection(String id) implements OnboardingInput {
        public Selection {
            java.util.Objects.requireNonNull(id, "id");
        }
    }

    static OnboardingInput text(String body) {
        return new Text(body);
    }

    static OnboardingInput selection(String id) {
        return new Selection(id);
    }
}
