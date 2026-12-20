package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.ChartCacheService;
import com.celestia.guardrail.SelfHarmSignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every transition of data-model.md's table, <b>and every self-loop</b>
 * (SPEC-017 T022).
 *
 * <p>The self-loops carry as much weight as the advances: an answer that fails to
 * parse or validate must leave {@code after == before} (FR-012, contract guarantee
 * 4). That is what makes a re-ask structurally incapable of moving the flow, so
 * no field can be filled by a value validation did not admit.
 */
class OnboardingFlowTest {

    private FakeOnboardingStore store;
    private BirthDataStore births;
    private ChartCacheService charts;
    private CodedOnboardingFlow flow;

    @BeforeEach
    void setUp() {
        store = new FakeOnboardingStore();
        births = mock(BirthDataStore.class);
        charts = mock(ChartCacheService.class);
        flow = OnboardingFixtures.flow(store, OnboardingFixtures.geocoder(), births, charts);
    }

    private OnboardingStep say(String text) {
        return flow.advance(USER, OnboardingInput.text(text), SelfHarmSignal.NONE);
    }

    private OnboardingStep tap(String id) {
        return flow.advance(USER, OnboardingInput.selection(id), SelfHarmSignal.NONE);
    }

    /** Walks consent → name → date → time → place, leaving the flow at confirmation. */
    private void walkToConfirmation() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        say("4:30 am");
        say("Pune");
    }

    // ---- the happy path --------------------------------------------------

    @Test
    @DisplayName("a new number is asked for consent first, and nothing else")
    void firstMessageAsksConsent() {
        OnboardingStep step = say("hello");

        assertThat(step.before()).isEqualTo(OnboardingState.NEW);
        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_CONSENT);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.CONSENT_ASK);
    }

    @Test
    @DisplayName("the four questions are asked one at a time, in order")
    void oneFieldAtATime() {
        say("hello");
        assertThat(replyText(say("yes"))).isEqualTo(OnboardingMessages.NAME_ASK);
        assertThat(replyText(say("Raghvendra"))).isEqualTo(OnboardingMessages.BIRTH_DATE_ASK);
        assertThat(replyText(say("12 august 1990"))).isEqualTo(OnboardingMessages.BIRTH_TIME_ASK);
        assertThat(replyText(say("4:30 am"))).isEqualTo(OnboardingMessages.BIRTH_PLACE_ASK);
    }

    @Test
    @DisplayName("confirming writes one birth_data row, computes the chart, and drops the draft")
    void completionWritesEverythingOnce() {
        walkToConfirmation();
        OnboardingStep step = say("yes");

        assertThat(step.completion()).isEqualTo(OnboardingStep.Completion.COMPLETED);
        assertThat(step.after()).isEqualTo(OnboardingState.ONBOARDED);
        verify(births, times(1)).save(anyLong(), anyString(), anyString(), any());
        // FR-036: the chart is computed at completion and nowhere earlier.
        verify(charts, times(1)).natalChart(USER.id());
        assertThat(store.hasDraft(USER.id())).isFalse();
    }

    @Test
    @DisplayName("FR-023: completion says plainly that answering is a separate gate")
    void completionIsHonestAboutEntitlement() {
        walkToConfirmation();

        String reply = replyText(say("yes"));

        assertThat(reply).isEqualTo(OnboardingMessages.COMPLETED_NOT_ENTITLED);
        assertThat(reply).contains("isn't open for readings");
    }

    @Test
    @DisplayName("FR-036: no chart is computed before completion")
    void noChartBeforeCompletion() {
        walkToConfirmation();

        verify(charts, never()).natalChart(anyLong());
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("applies() stops claiming ordinary messages once the user is onboarded")
    void appliesUntilOnboarded() {
        OnboardingInput question = OnboardingInput.text("when will I get married?");
        assertThat(flow.applies(USER, question)).isTrue();
        walkToConfirmation();
        assertThat(flow.applies(USER, question)).isTrue();

        say("yes");

        // A question now belongs to the answering path...
        assertThat(flow.applies(USER, question)).isFalse();
        // ...but a correction is still onboarding's (FR-025).
        assertThat(flow.applies(USER, OnboardingInput.text("change my birth time"))).isTrue();
    }

    // ---- the self-loops (FR-012) ----------------------------------------

    @Test
    @DisplayName("FR-012: an unparseable date does not advance the state")
    void unparseableDateIsASelfLoop() {
        say("hello");
        say("yes");
        say("Raghvendra");

        OnboardingStep step = say("when I was young");

        assertThat(step.advanced()).isFalse();
        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_BIRTH_DATE);
        assertThat(store.draft(USER.id()).birthDate()).isEmpty();
    }

    @Test
    @DisplayName("FR-013: an ambiguous date asks which was meant and does not advance")
    void ambiguousDateAsks() {
        say("hello");
        say("yes");
        say("Raghvendra");

        OnboardingStep step = say("12/8/1990");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).contains("12 August 1990").contains("8 December 1990");
        assertThat(store.draft(USER.id()).birthDate()).isEmpty();
    }

    @Test
    @DisplayName("FR-021: confirmation is explicit — an unrelated message is not a yes")
    void confirmationIsExplicit() {
        walkToConfirmation();

        OnboardingStep step = say("ok what about my career");

        assertThat(step.advanced()).isFalse();
        assertThat(step.completion()).isEqualTo(OnboardingStep.Completion.IN_PROGRESS);
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("declining confirmation starts the four questions again, keeping consent")
    void decliningConfirmationRestartsTheQuestions() {
        walkToConfirmation();

        OnboardingStep step = say("no");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_NAME);
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
    }

    // ---- unknown birth time (FR-014) ------------------------------------

    @Test
    @DisplayName("FR-014: an unknown time advances the flow and is recorded as unknown")
    void unknownTimeIsRecordedNotGuessed() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");

        OnboardingStep step = say("I don't know");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_BIRTH_PLACE);
        assertThat(store.draft(USER.id()).birthTimeKnown()).contains(false);
        assertThat(store.draft(USER.id()).birthTime()).isEmpty();
    }

    // ---- the place (US4) -------------------------------------------------

    @Test
    @DisplayName("one candidate resolves straight to confirmation")
    void singleCandidateResolves() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        say("4:30 am");

        OnboardingStep step = say("Pune");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_CONFIRMATION);
        assertThat(replyText(step)).contains("Pune").contains("Raghvendra").contains("12 August 1990");
    }

    @Test
    @DisplayName("a tapped row resolves against what was offered")
    void tappedRowResolves() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        say("4:30 am");
        say("Nashik");

        OnboardingStep step = tap(OnboardingFixtures.NASHIK.id());

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_CONFIRMATION);
        assertThat(store.draft(USER.id()).chosenCandidate()).contains(OnboardingFixtures.NASHIK);
    }

    @Test
    @DisplayName("\"none of these\" goes back to the place question rather than nowhere")
    void noneOfTheseReopensThePlaceQuestion() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        say("4:30 am");
        say("Nashik");

        OnboardingStep step = tap(OnboardingMessages.PLACE_CHOICE_NONE_ID);

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_BIRTH_PLACE);
    }

    // ---- resume (SC-008) -------------------------------------------------

    @Test
    @DisplayName("SC-008: a flow resumes at the question it stopped at, from stored state alone")
    void resumesFromStoredState() {
        say("hello");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");

        // A new flow instance over the same store: nothing is held in memory.
        CodedOnboardingFlow resumed =
                OnboardingFixtures.flow(store, OnboardingFixtures.geocoder(), births, charts);
        OnboardingStep step = resumed.advance(USER, OnboardingInput.text("4:30 am"), SelfHarmSignal.NONE);

        assertThat(step.before()).isEqualTo(OnboardingState.AWAITING_BIRTH_TIME);
        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_BIRTH_PLACE);
    }
}
