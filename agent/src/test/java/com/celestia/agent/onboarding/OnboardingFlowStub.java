package com.celestia.agent.onboarding;

import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.channel.whatsapp.OutboundMessage.TextMessage;
import com.celestia.guardrail.SelfHarmSignal;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An {@link OnboardingFlow} for tests of the <em>answering</em> path.
 *
 * <p><b>Defaults to not applying</b>, so SPEC-012's existing tests exercise the
 * path they were written for: a user who is already onboarded goes to entitlement,
 * the permit and the model exactly as before. Flipping {@link #applies(boolean)}
 * is how a test asserts that an un-onboarded sender reaches the flow
 * <em>instead of</em> being turned away (SPEC-017 FR-034).
 *
 * <p>It counts its own calls, which is what lets a test assert the dispatch
 * happened at all rather than inferring it from a reply.
 */
public final class OnboardingFlowStub implements OnboardingFlow {

    private final AtomicInteger advances = new AtomicInteger();
    private boolean applies;
    private String reply = "onboarding question";

    public OnboardingFlowStub() {
        this(false);
    }

    public OnboardingFlowStub(boolean applies) {
        this.applies = applies;
    }

    public OnboardingFlowStub applies(boolean value) {
        this.applies = value;
        return this;
    }

    public OnboardingFlowStub replying(String value) {
        this.reply = value;
        return this;
    }

    public int advances() {
        return advances.get();
    }

    @Override
    public boolean applies(AppUserRef user, OnboardingInput input) {
        return applies;
    }

    @Override
    public OnboardingStep advance(AppUserRef user, OnboardingInput input, SelfHarmSignal selfHarm) {
        advances.incrementAndGet();
        return new OnboardingStep(
                new TextMessage(user.phoneE164(), reply),
                OnboardingState.AWAITING_NAME,
                OnboardingState.AWAITING_BIRTH_DATE,
                OnboardingStep.Completion.IN_PROGRESS);
    }
}
