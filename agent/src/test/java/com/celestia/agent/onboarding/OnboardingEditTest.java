package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.celestia.agent.onboarding.parse.EditRequestParser;
import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.ChartCacheService;
import com.celestia.agent.persistence.store.StoredBirth;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.ResolvedBirth;
import com.celestia.geo.time.TimeshapeTimeZoneResolver;
import com.celestia.guardrail.SelfHarmSignal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Correcting one detail after the fact (SPEC-017 T057, T058 — FR-025 to FR-027,
 * SC-009).
 *
 * <p>Runs on the stub tier, so it needs no database: what it proves is that the
 * <b>right</b> store calls are made with the <b>right</b> values — only the named
 * field changes, and the cache is invalidated. That the writes then land is
 * {@code OnboardingEditIT}'s job.
 */
class OnboardingEditTest {

    private FakeOnboardingStore store;
    private BirthDataStore births;
    private ChartCacheService charts;
    private CodedOnboardingFlow flow;

    /** An already-onboarded user: born 12 Aug 1990, 04:30, Pune. */
    private static StoredBirth existing() {
        ResolvedBirth resolved = new BirthMomentResolver(new TimeshapeTimeZoneResolver())
                .resolve(OnboardingFixtures.PUNE, LocalDate.of(1990, 8, 12), LocalTime.of(4, 30), null);
        return new StoredBirth("Raghvendra", "Pune", resolved);
    }

    @BeforeEach
    void setUp() {
        store = new FakeOnboardingStore();
        births = mock(BirthDataStore.class);
        charts = mock(ChartCacheService.class);
        when(births.load(anyLong())).thenReturn(Optional.of(existing()));
        flow = OnboardingFixtures.flow(store, OnboardingFixtures.geocoder(), births, charts);
        store.state(USER.id(), OnboardingState.ONBOARDED);
    }

    private OnboardingStep say(String text) {
        return flow.advance(USER, OnboardingInput.text(text), SelfHarmSignal.NONE);
    }

    // ---- routing ---------------------------------------------------------

    @Test
    @DisplayName("FR-025: a correction from an onboarded user belongs to the flow; a question does not")
    void onlyCorrectionsAreClaimed() {
        assertThat(flow.applies(USER, OnboardingInput.text("change my birth time"))).isTrue();
        assertThat(flow.applies(USER, OnboardingInput.text("my birth time is wrong"))).isTrue();
        assertThat(flow.applies(USER, OnboardingInput.text("when will I get married?"))).isFalse();
        assertThat(flow.applies(USER, OnboardingInput.text("thanks!"))).isFalse();
    }

    @Test
    @DisplayName("FR-025: only the named field is re-asked")
    void onlyTheNamedFieldIsReasked() {
        OnboardingStep step = say("change my birth time");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_EDIT_VALUE);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.BIRTH_TIME_ASK);
        assertThat(store.draft(USER.id()).editingField()).contains(EditRequestParser.Field.BIRTH_TIME);
    }

    @Test
    @DisplayName("naming two fields at once asks which, rather than picking one")
    void twoFieldsAtOnceAsks() {
        OnboardingStep step = say("change my birth time and place");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.EDIT_WHICH_FIELD);
    }

    // ---- applying (FR-026, SC-009) ---------------------------------------

    @Test
    @DisplayName("FR-026: a confirmed change updates the row and INVALIDATES the cached chart")
    void confirmedChangeInvalidatesTheCache() {
        say("change my birth time");
        say("6:15 am");

        OnboardingStep step = say("yes");

        assertThat(step.after()).isEqualTo(OnboardingState.ONBOARDED);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.EDIT_SAVED);
        verify(charts, times(1)).invalidate(USER.id());
        verify(charts, times(1)).natalChart(USER.id());
    }

    @Test
    @DisplayName("SC-009: the changed field changes and the untouched ones do not")
    void onlyTheChangedFieldChanges() {
        say("change my birth time");
        say("6:15 am");
        say("yes");

        ArgumentCaptor<ResolvedBirth> saved = ArgumentCaptor.forClass(ResolvedBirth.class);
        verify(births).save(eq(USER.id()), eq("Raghvendra"), eq("Pune"), saved.capture());

        ResolvedBirth r = saved.getValue();
        assertThat(r.localDateTime().toLocalTime()).isEqualTo(LocalTime.of(6, 15));
        // Untouched: the date and the place are exactly what they were.
        assertThat(r.localDateTime().toLocalDate()).isEqualTo(LocalDate.of(1990, 8, 12));
        assertThat(r.latitude()).isEqualTo(OnboardingFixtures.PUNE.latitude());
    }

    @Test
    @DisplayName("changing the date leaves the time alone")
    void changingTheDateKeepsTheTime() {
        say("change my birth date");
        say("13 august 1990");
        say("yes");

        ArgumentCaptor<ResolvedBirth> saved = ArgumentCaptor.forClass(ResolvedBirth.class);
        verify(births).save(anyLong(), anyString(), anyString(), saved.capture());

        assertThat(saved.getValue().localDateTime().toLocalDate()).isEqualTo(LocalDate.of(1990, 8, 13));
        assertThat(saved.getValue().localDateTime().toLocalTime()).isEqualTo(LocalTime.of(4, 30));
    }

    @Test
    @DisplayName("an unparseable new value is re-asked and nothing is written")
    void unparseableNewValueIsReasked() {
        say("change my birth time");

        OnboardingStep step = say("sometime in the morning-ish");

        assertThat(step.advanced()).isFalse();
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
        verify(charts, never()).invalidate(anyLong());
    }

    // ---- T058: abandoning (FR-027) ---------------------------------------

    @Test
    @DisplayName("FR-027: saying no leaves the previously confirmed details in force")
    void sayingNoChangesNothing() {
        say("change my birth time");
        say("6:15 am");

        OnboardingStep step = say("no");

        assertThat(step.after()).isEqualTo(OnboardingState.ONBOARDED);
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.EDIT_ABANDONED);
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
        verify(charts, never()).invalidate(anyLong());
        // The draft is gone, so the abandoned value cannot leak into a later edit.
        assertThat(store.hasDraft(USER.id())).isFalse();
    }

    @Test
    @DisplayName("FR-027: an abandoned edit never leaves the user with less than they had")
    void abandonedMidEditKeepsEverything() {
        say("change my birth time");
        // The user stops replying: nothing further arrives at all.

        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
        verify(charts, never()).invalidate(anyLong());
        // Their stored birth is untouched and still loadable.
        assertThat(births.load(USER.id())).isPresent();
    }

    @Test
    @DisplayName("an unrecognised answer to the edit confirmation re-asks rather than applying")
    void editConfirmationIsExplicit() {
        say("change my birth time");
        say("6:15 am");

        OnboardingStep step = say("hmm");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.EDIT_CONFIRM_REASK);
        verify(births, never()).save(anyLong(), anyString(), anyString(), any());
    }
}
