package com.celestia.agent.onboarding;

import com.celestia.channel.whatsapp.OutboundMessage;
import java.util.Objects;

/**
 * What one step of the flow produced (SPEC-017, contracts/onboarding-fsm.md).
 *
 * @param reply what to send — text, or an interactive list when a place is
 *     ambiguous
 * @param before the state the user was in
 * @param after the state they are in now. <b>Equal to {@code before} whenever the
 *     answer failed to parse or validate</b> (FR-012), which is what makes a
 *     re-ask structurally incapable of advancing the flow
 * @param completion whether this step finished onboarding, declined it, or left it
 *     in progress
 */
public record OnboardingStep(
        OutboundMessage reply, OnboardingState before, OnboardingState after, Completion completion) {

    public enum Completion {
        IN_PROGRESS,
        /** {@code birth_data} was written and the chart computed on this step. */
        COMPLETED,
        DECLINED,
        /** A confirmed "forget me": everything held about this user is gone. */
        DELETED
    }

    public OnboardingStep {
        Objects.requireNonNull(reply, "reply");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(completion, "completion");
    }

    /** Whether the state moved. False for every re-ask. */
    public boolean advanced() {
        return before != after;
    }
}
