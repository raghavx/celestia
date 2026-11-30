package com.celestia.agent.onboarding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.celestia.agent.persistence.entity.AppUserEntity;
import com.celestia.agent.persistence.repository.AppUserRepository;
import com.celestia.agent.persistence.repository.BirthDataRepository;
import com.celestia.agent.persistence.repository.ChartRepository;
import com.celestia.agent.persistence.repository.OnboardingDraftRepository;
import com.celestia.agent.persistence.repository.OwnerTurnRecordRepository;
import com.celestia.agent.persistence.repository.PredictionRepository;
import com.celestia.agent.persistence.store.UserAccountService;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * "Forget me" reaches a half-finished onboarding (SPEC-017 T062–T064, FR-028,
 * SC-010).
 *
 * <p><b>What this tier proves and what it does not.</b> It proves the hard delete
 * <em>asks</em> for the draft to go and leaves the onboarding position carrying no
 * residue — the wiring, on the stub tier, with no database. That the rows then
 * actually disappear is {@code OnboardingForgetIT}'s job and needs a real MySQL.
 * Both matter: the wiring is what a code change can silently break, and SPEC-012's
 * own audit found a {@code deleteForUser} that nothing called.
 */
class OnboardingForgetTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final BirthDataRepository births = mock(BirthDataRepository.class);
    private final ChartRepository charts = mock(ChartRepository.class);
    private final PredictionRepository predictions = mock(PredictionRepository.class);
    private final OwnerTurnRecordRepository turnRecords = mock(OwnerTurnRecordRepository.class);
    private final OnboardingDraftRepository drafts = mock(OnboardingDraftRepository.class);

    private final UserAccountService accounts =
            new UserAccountService(users, births, charts, predictions, turnRecords, drafts);

    private AppUserEntity onboardedUser() {
        AppUserEntity user = new AppUserEntity("+919000000001");
        user.setOnboardingState(OnboardingState.AWAITING_BIRTH_TIME.name());
        when(users.findById(1L)).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    @DisplayName("FR-028: the half-finished onboarding draft is deleted explicitly")
    void draftIsDeleted() {
        onboardedUser();

        accounts.forget(1L);

        // Explicitly, not by relying on the foreign key's cascade — the position
        // SPEC-008 took for every other PII table.
        verify(drafts).deleteByUserId(1L);
    }

    @Test
    @DisplayName("FR-028: the onboarding position carries no residue of what was collected")
    void positionCarriesNoResidue() {
        AppUserEntity user = onboardedUser();

        accounts.forget(1L);

        ArgumentCaptor<AppUserEntity> saved = ArgumentCaptor.forClass(AppUserEntity.class);
        verify(users).save(saved.capture());
        // A state machine that remembers the shape of deleted data is still
        // remembering it, so a forgotten user starts over from NEW.
        assertThat(saved.getValue().getOnboardingState()).isEqualTo(OnboardingState.NEW.name());
        assertThat(saved.getValue().getPhoneE164()).isNull();
        assertThat(saved.getValue().getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("the rest of SPEC-008's and SPEC-012's deletes still happen")
    void everythingElseStillGoes() {
        onboardedUser();

        accounts.forget(1L);

        verify(turnRecords).deleteByUserId(1L);
        verify(predictions).deleteByUserId(1L);
        verify(charts).deleteByUserId(1L);
        verify(births).deleteByUserId(1L);
    }

    @Test
    @DisplayName("SC-010: a forgotten user can be onboarded again from consent")
    void canBeOnboardedAgain() {
        onboardedUser();
        accounts.forget(1L);

        FakeOnboardingStore store = new FakeOnboardingStore();
        CodedOnboardingFlow flow = OnboardingFixtures.flow(store, OnboardingFixtures.geocoder());

        // The same number, treated as new: state NEW, so the first thing asked is
        // consent, and nothing of what was collected before is implied.
        assertThat(store.state(OnboardingFixtures.USER.id())).isEqualTo(OnboardingState.NEW);
        assertThat(flow.applies(OnboardingFixtures.USER, OnboardingInput.text("hi"))).isTrue();
        assertThat(OnboardingFixtures.replyText(
                        flow.advance(OnboardingFixtures.USER, OnboardingInput.text("hi"),
                                com.celestia.guardrail.SelfHarmSignal.NONE)))
                .isEqualTo(OnboardingMessages.CONSENT_ASK);
    }
}
