package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.celestia.agent.onboarding.parse.ForgetRequestParser;
import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.ChartCacheService;
import com.celestia.agent.persistence.store.StoredBirth;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.time.TimeshapeTimeZoneResolver;
import com.celestia.guardrail.SelfHarmSignal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * "Forget me" (Constitution VII).
 *
 * <p><b>Why this exists.</b> The consent message promises, in writing, that the
 * user can "delete everything at any time by saying 'forget me'" — and until this
 * was wired, saying it did nothing at all. The promise was made in two places and
 * kept in none. Found by driving the flow in a browser, not by reading it.
 *
 * <p>The false-positive tests carry more weight than the happy path. Deleting on
 * a phrase the user did not mean is irreversible, and <em>"will my husband forget
 * me?"</em> is an ordinary astrology question.
 */
class ForgetMeTest {

    private FakeOnboardingStore store;
    private UserAccountService accounts;
    private BirthDataStore births;
    private CodedOnboardingFlow flow;

    private static StoredBirth existing() {
        return new StoredBirth("Raghvendra", "Pune",
                new BirthMomentResolver(new TimeshapeTimeZoneResolver())
                        .resolve(OnboardingFixtures.PUNE, LocalDate.of(1990, 8, 12), LocalTime.of(4, 30), null));
    }

    @BeforeEach
    void setUp() {
        store = new FakeOnboardingStore();
        accounts = mock(UserAccountService.class);
        births = mock(BirthDataStore.class);
        flow = OnboardingFixtures.flow(
                store, OnboardingFixtures.geocoder(), births, mock(ChartCacheService.class), accounts, false);
    }

    private OnboardingStep say(String text) {
        return flow.advance(USER, OnboardingInput.text(text), SelfHarmSignal.NONE);
    }

    // ---- the parser: the dangerous direction first -----------------------

    @ParameterizedTest
    @ValueSource(strings = {
        "will my husband forget me?",
        "will he forget me",
        "does my wife forget me sometimes",
        "I am scared my family will forget me",
        "forget me not flowers in my chart",
        "should I delete my social media",
        "can you delete my last message",
        "when will I get married?",
    })
    @DisplayName("a phrase inside an ordinary question is NOT a deletion request")
    void neverFiresOnAnOrdinaryQuestion(String text) {
        // The whole point. A substring search would delete the chart of someone
        // asking about their marriage, and nothing could undo it.
        assertThat(new ForgetRequestParser().isForgetRequest(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "forget me", "Forget me", "FORGET ME", "forget me.", "forget me!",
        "please forget me", "forget me please", "kindly forget my data",
        "delete my data", "delete everything", "delete my account",
        "remove my details", "erase my data", "wipe everything",
        "forget about me", "delete all my data",
    })
    @DisplayName("a message that is essentially only the request IS one")
    void firesOnARealRequest(String text) {
        assertThat(new ForgetRequestParser().isForgetRequest(text)).isTrue();
    }

    // ---- the flow claims it ---------------------------------------------

    @Test
    @DisplayName("an onboarded user's deletion request belongs to the flow, not the answering path")
    void appliesToAnOnboardedUser() {
        store.state(USER.id(), OnboardingState.ONBOARDED);

        assertThat(flow.applies(USER, OnboardingInput.text("forget me"))).isTrue();
        // ...while a question still does not.
        assertThat(flow.applies(USER, OnboardingInput.text("when will I get married?"))).isFalse();
    }

    // ---- it confirms before deleting ------------------------------------

    @Test
    @DisplayName("a request confirms first and deletes NOTHING yet")
    void confirmsBeforeDeleting() {
        store.state(USER.id(), OnboardingState.ONBOARDED);

        OnboardingStep step = say("forget me");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_DELETE_CONFIRMATION);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.FORGET_CONFIRM_ASK);
        assertThat(replyText(step)).contains("cannot be undone");
        verify(accounts, never()).forget(anyLong());
    }

    @Test
    @DisplayName("an unclear answer to the confirmation deletes nothing — \"not yet\" is the safe reading")
    void unclearAnswerDeletesNothing() {
        store.state(USER.id(), OnboardingState.AWAITING_DELETE_CONFIRMATION);

        OnboardingStep step = say("hmm maybe");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.FORGET_CONFIRM_REASK);
        verify(accounts, never()).forget(anyLong());
    }

    @Test
    @DisplayName("confirming calls the ONE hard delete, and the flow deletes nothing itself")
    void confirmingCallsForget() {
        store.state(USER.id(), OnboardingState.AWAITING_DELETE_CONFIRMATION);

        OnboardingStep step = say("yes");

        verify(accounts).forget(USER.id());
        assertThat(step.completion()).isEqualTo(OnboardingStep.Completion.DELETED);
        assertThat(step.after()).isEqualTo(OnboardingState.NEW);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.FORGET_DONE);
    }

    @Test
    @DisplayName("declining puts an ONBOARDED user back where they were")
    void decliningRestoresOnboarded() {
        when(births.load(anyLong())).thenReturn(Optional.of(existing()));
        store.state(USER.id(), OnboardingState.AWAITING_DELETE_CONFIRMATION);

        OnboardingStep step = say("no");

        assertThat(step.after()).isEqualTo(OnboardingState.ONBOARDED);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.FORGET_CANCELLED);
        verify(accounts, never()).forget(anyLong());
    }

    // ---- mid-onboarding (FR-028) ----------------------------------------

    @Test
    @DisplayName("FR-028: it reaches a HALF-FINISHED onboarding too")
    void worksMidOnboarding() {
        say("hi");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        assertThat(store.state(USER.id())).isEqualTo(OnboardingState.AWAITING_BIRTH_TIME);

        say("forget me");
        OnboardingStep step = say("yes");

        verify(accounts).forget(USER.id());
        assertThat(step.completion()).isEqualTo(OnboardingStep.Completion.DELETED);
    }

    @Test
    @DisplayName("declining mid-onboarding resumes at the question it interrupted, derived from the draft")
    void decliningMidOnboardingResumes() {
        say("hi");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");

        say("forget me");
        OnboardingStep step = say("no");

        // Derived from what is stored, not remembered: name and date are present,
        // the time is not, so the time is what it goes back to asking.
        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_BIRTH_TIME);
        verify(accounts, never()).forget(anyLong());
    }

    @Test
    @DisplayName("it works even before consent — there is nothing to keep, and saying no must not strand them")
    void worksBeforeConsent() {
        say("hi");
        assertThat(store.state(USER.id())).isEqualTo(OnboardingState.AWAITING_CONSENT);

        say("forget me");
        OnboardingStep step = say("no");

        assertThat(step.after()).isEqualTo(OnboardingState.NEW);
    }

    // ---- FR-023: the completion message tells the truth -----------------

    @Test
    @DisplayName("FR-023: an UNENTITLED user is told readings are not open")
    void completionForAStranger() {
        CodedOnboardingFlow stranger = OnboardingFixtures.flow(
                store, OnboardingFixtures.geocoder(), births, mock(ChartCacheService.class), accounts, false);
        when(births.load(anyLong())).thenReturn(Optional.empty());

        String reply = walkToCompletion(stranger);

        assertThat(reply).isEqualTo(OnboardingMessages.COMPLETED_NOT_ENTITLED);
        assertThat(reply).contains("isn't open for readings");
    }

    @Test
    @DisplayName("FR-023: an ENTITLED user is told they can ask now — the old message was simply false")
    void completionForAnEntitledUser() {
        CodedOnboardingFlow entitled = OnboardingFixtures.flow(
                store, OnboardingFixtures.geocoder(), births, mock(ChartCacheService.class), accounts, true);

        String reply = walkToCompletion(entitled);

        assertThat(reply).isEqualTo(OnboardingMessages.COMPLETED_ENTITLED);
        assertThat(reply).contains("You can ask me about it now");
        // The defect this test exists for: an allow-listed user used to be told
        // readings were closed, then got a full reading on the next message.
        assertThat(reply).doesNotContain("isn't open for readings");
    }

    private String walkToCompletion(CodedOnboardingFlow f) {
        for (String m : new String[] {"hi", "yes", "Raghvendra", "12 august 1990", "4:30 am", "Pune"}) {
            f.advance(USER, OnboardingInput.text(m), SelfHarmSignal.NONE);
        }
        return replyText(f.advance(USER, OnboardingInput.text("yes"), SelfHarmSignal.NONE));
    }
}
