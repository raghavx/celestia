package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.guardrail.SelfHarmSignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Nothing personal before permission (SPEC-017 T032, T033 — FR-006, FR-007,
 * SC-002).
 *
 * <p><b>Asserted on what is stored, not on what the flow intended to store.</b>
 * The guarantee is structural rather than a check: the draft row is created
 * <em>when consent is recorded</em>, so until then there is nowhere to put a birth
 * detail at all.
 */
class ConsentBeforeCollectionTest {

    private FakeOnboardingStore store;
    private CodedOnboardingFlow flow;

    @BeforeEach
    void setUp() {
        store = new FakeOnboardingStore();
        flow = OnboardingFixtures.flow(store, OnboardingFixtures.geocoder());
    }

    private OnboardingStep say(String text) {
        return flow.advance(USER, OnboardingInput.text(text), SelfHarmSignal.NONE);
    }

    @Test
    @DisplayName("SC-002: no draft and no birth detail exists while consent is unanswered")
    void nothingHeldBeforeConsent() {
        say("hi");

        assertThat(store.state(USER.id())).isEqualTo(OnboardingState.AWAITING_CONSENT);
        // There is no row, so there is nowhere a birth detail could be.
        assertThat(store.hasDraft(USER.id())).isFalse();
        assertThat(store.holdsAnyBirthDetail(USER.id())).isFalse();
    }

    @Test
    @DisplayName("FR-006: a birth detail sent before consent is not stored")
    void birthDetailsSentEarlyAreNotStored() {
        say("hi");

        // The user volunteers everything before answering the consent question.
        say("My name is Raghvendra, born 12 august 1990 at 4:30am in Pune");

        assertThat(store.holdsAnyBirthDetail(USER.id())).isFalse();
        assertThat(store.hasDraft(USER.id())).isFalse();
        // And the flow is still waiting on the same question.
        assertThat(store.state(USER.id())).isEqualTo(OnboardingState.AWAITING_CONSENT);
    }

    @Test
    @DisplayName("the draft appears only once consent is given")
    void draftCreatedOnConsent() {
        say("hi");
        assertThat(store.hasDraft(USER.id())).isFalse();

        say("yes");

        assertThat(store.hasDraft(USER.id())).isTrue();
        assertThat(store.holdsAnyBirthDetail(USER.id())).isFalse();
    }

    @Test
    @DisplayName("an unrecognised answer to the consent question re-asks and stores nothing")
    void consentReasked() {
        say("hi");

        OnboardingStep step = say("who is this");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.CONSENT_REASK);
        assertThat(store.hasDraft(USER.id())).isFalse();
    }

    // ---- T033: the decline path ------------------------------------------

    @Test
    @DisplayName("FR-007: declining is told plainly, stores nothing, and is terminal")
    void decliningIsPlainAndTerminal() {
        say("hi");

        OnboardingStep step = say("no");

        assertThat(step.completion()).isEqualTo(OnboardingStep.Completion.DECLINED);
        assertThat(step.after()).isEqualTo(OnboardingState.DECLINED);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.CONSENT_DECLINED);
        assertThat(store.hasDraft(USER.id())).isFalse();
    }

    @Test
    @DisplayName("FR-007: a declined user is not asked again unprompted")
    void notAskedAgainUnprompted() {
        say("hi");
        say("no");

        OnboardingStep step = say("hello?");

        assertThat(step.advanced()).isFalse();
        assertThat(step.after()).isEqualTo(OnboardingState.DECLINED);
        assertThat(store.hasDraft(USER.id())).isFalse();
    }

    @Test
    @DisplayName("FR-007: a declined user can reopen it themselves and resume from the beginning")
    void canReopenAfterDeclining() {
        say("hi");
        say("no");

        OnboardingStep step = say("start");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_CONSENT);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.CONSENT_ASK);

        assertThat(say("yes").after()).isEqualTo(OnboardingState.AWAITING_NAME);
        assertThat(store.hasDraft(USER.id())).isTrue();
    }
}
