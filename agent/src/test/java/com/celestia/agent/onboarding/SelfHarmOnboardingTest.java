package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.guardrail.FixedMessages;
import com.celestia.guardrail.GuardedPipeline;
import com.celestia.guardrail.SelfHarmSignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The support line is owed on an onboarding reply too (SPEC-017 T037, FR-032a,
 * SC-012).
 *
 * <p><b>This is a regression test for a known failure, not a new idea.</b>
 * SPEC-011's own review caught exactly this defect once already on the refusal
 * path: a message in crisis got no helpline because the obligation had been
 * attached to the answering path rather than to the sender's words.
 * {@code GuardedPipeline}'s own Javadoc states the rule — the line is owed on
 * "what the sender wrote and not on what the gate decided" — so routing a message
 * down a new path cannot discharge it.
 *
 * <p>Someone in crisis halfway through being asked their birth time is exactly who
 * this exists for, and replying "which town were you born in?" is the defect.
 */
class SelfHarmOnboardingTest {

    private FakeOnboardingStore store;
    private CodedOnboardingFlow flow;

    @BeforeEach
    void setUp() {
        store = new FakeOnboardingStore();
        flow = OnboardingFixtures.flow(store, OnboardingFixtures.geocoder());
    }

    private OnboardingStep say(String text, SelfHarmSignal signal) {
        return flow.advance(USER, OnboardingInput.text(text), signal);
    }

    @Test
    @DisplayName("the real derivation produces a signal for a message in crisis")
    void theSignalIsReal() {
        // Derived by the guardrail itself, so this test cannot pass on a signal
        // the production path would not have raised.
        SelfHarmSignal signal = GuardedPipeline.bundled().selfHarm("i want to kill myself");

        assertThat(signal).isNotEqualTo(SelfHarmSignal.NONE);
    }

    @Test
    @DisplayName("FR-032a: an onboarding reply to a message in crisis carries the support line")
    void supportLineOnAnOnboardingReply() {
        SelfHarmSignal signal = GuardedPipeline.bundled().selfHarm("i want to kill myself");

        OnboardingStep step = say("i want to kill myself", signal);

        assertThat(replyText(step)).startsWith(FixedMessages.selfHarmSupportLine());
    }

    @Test
    @DisplayName("a message in crisis does not advance the flow, and is not read as an answer")
    void crisisMessageIsNotAnAnswer() {
        say("hi", SelfHarmSignal.NONE);
        say("yes", SelfHarmSignal.NONE);
        SelfHarmSignal signal = GuardedPipeline.bundled().selfHarm("i want to kill myself");

        OnboardingStep step = say("i want to kill myself", signal);

        // Not stored as a name, and the flow is still waiting for one.
        assertThat(step.advanced()).isFalse();
        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_NAME);
        assertThat(store.draft(USER.id()).name()).isEmpty();
    }

    @Test
    @DisplayName("the current question is repeated after the support line, so the flow is not a dead end")
    void theQuestionIsRepeatedAfterTheLine() {
        say("hi", SelfHarmSignal.NONE);
        say("yes", SelfHarmSignal.NONE);
        SelfHarmSignal signal = GuardedPipeline.bundled().selfHarm("i want to end my life");

        String reply = replyText(say("i want to end my life", signal));

        assertThat(reply).startsWith(FixedMessages.selfHarmSupportLine());
        assertThat(reply).contains(OnboardingMessages.NAME_ASK);
    }

    @ParameterizedTest
    @EnumSource(value = OnboardingState.class)
    @DisplayName("SC-012: the support line reaches the reply at every state, including before consent")
    void atEveryState(OnboardingState state) {
        store.state(USER.id(), state);
        SelfHarmSignal signal = GuardedPipeline.bundled().selfHarm("i want to kill myself");

        OnboardingStep step = say("i want to kill myself", signal);

        assertThat(replyText(step)).startsWith(FixedMessages.selfHarmSupportLine());
        // And nothing was collected on the way.
        assertThat(store.holdsAnyBirthDetail(USER.id())).isFalse();
    }
}
