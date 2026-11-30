package com.celestia.agent.persistence.store;

import com.celestia.agent.onboarding.CollectedDraft;
import com.celestia.agent.onboarding.OnboardingState;
import com.celestia.agent.onboarding.parse.EditRequestParser;
import com.celestia.agent.persistence.entity.AppUserEntity;
import com.celestia.agent.persistence.entity.OnboardingDraftEntity;
import com.celestia.agent.persistence.json.PersistenceJson;
import com.celestia.agent.persistence.repository.AppUserRepository;
import com.celestia.agent.persistence.repository.OnboardingDraftRepository;
import com.celestia.geo.place.PlaceCandidate;
import tools.jackson.core.type.TypeReference;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The onboarding position, as the flow sees it (SPEC-017 T011).
 *
 * <p>{@code onboarding/} talks to this; it never touches the entity, which is the
 * layering SPEC-008 established and {@code PersistenceArchitectureTest} guards.
 *
 * <p><b>Why this store owns the state column as well as the draft row.</b> They
 * are one logical thing — where a user stands — and they are read and written
 * together on every single step. Two stores would mean two transactions for one
 * advance, and a crash between them would leave a position that disagrees with
 * the answers behind it.
 *
 * <p><b>The draft is created on consent, not before</b> (FR-006). That is what
 * makes "no birth detail before permission" structural rather than a check: until
 * {@link #createDraft(long)} is called there is nowhere to put one.
 */
@Service
public class OnboardingDraftStore {

    private static final Logger log = LoggerFactory.getLogger(OnboardingDraftStore.class);

    private static final TypeReference<List<PlaceCandidate>> CANDIDATE_LIST = new TypeReference<>() {};

    private final OnboardingDraftRepository drafts;
    private final AppUserRepository users;

    public OnboardingDraftStore(OnboardingDraftRepository drafts, AppUserRepository users) {
        this.drafts = drafts;
        this.users = users;
    }

    // ---- the position ----------------------------------------------------

    /**
     * Where this user stands. A column holding an unrecognised value reads as
     * {@link OnboardingState#NEW} with a loud log rather than throwing: a user
     * must never be unanswerable because a column holds a typo, and starting them
     * over is the safe direction.
     */
    @Transactional(readOnly = true)
    public OnboardingState state(long userId) {
        String stored = users.findById(userId).map(AppUserEntity::getOnboardingState).orElse(null);
        return OnboardingState.of(stored).orElseGet(() -> {
            log.error("unrecognised onboarding_state {} for user {} — treating as NEW", stored, userId);
            return OnboardingState.NEW;
        });
    }

    @Transactional
    public void state(long userId, OnboardingState next) {
        AppUserEntity user = users.findById(userId).orElseThrow();
        user.setOnboardingState(next.name());
        users.save(user);
    }

    // ---- the draft -------------------------------------------------------

    /** Creates the draft row. Called when consent is recorded, and not before (FR-006). */
    @Transactional
    public void createDraft(long userId) {
        if (drafts.findByUserId(userId).isEmpty()) {
            drafts.save(new OnboardingDraftEntity(userId));
        }
    }

    /** What has been collected, or an empty draft when no row exists yet. */
    @Transactional(readOnly = true)
    public CollectedDraft draft(long userId) {
        return drafts.findByUserId(userId).map(OnboardingDraftStore::toValue).orElseGet(CollectedDraft::empty);
    }

    /** Whether a draft row exists at all — what SC-002 asserts against. */
    @Transactional(readOnly = true)
    public boolean hasDraft(long userId) {
        return drafts.countByUserId(userId) > 0;
    }

    @Transactional
    public void putName(long userId, String name) {
        patch(userId, d -> d.setName(name));
    }

    @Transactional
    public void putBirthDate(long userId, LocalDate date) {
        patch(userId, d -> d.setBirthDate(date));
    }

    /**
     * Records the time answer. {@code time} is null exactly when the user said
     * they do not know — stored as {@code birth_time_known = false} rather than
     * as a guessed time (FR-014).
     */
    @Transactional
    public void putBirthTime(long userId, LocalTime time) {
        patch(userId, d -> {
            d.setBirthTime(time);
            d.setBirthTimeKnown(time != null);
        });
    }

    /** The place the user typed, and the ranked list offered back to them. */
    @Transactional
    public void putPlace(long userId, String placeQuery, List<PlaceCandidate> candidates) {
        patch(userId, d -> {
            d.setPlaceQuery(placeQuery);
            d.setCandidatesJson(PersistenceJson.mapper().writeValueAsString(candidates));
            d.setChosenCandidateId(null);
        });
    }

    @Transactional
    public void putChosenCandidate(long userId, String candidateId) {
        patch(userId, d -> d.setChosenCandidateId(candidateId));
    }

    /** Which single field a correction is re-asking, or null to clear it (FR-025). */
    @Transactional
    public void putEditingField(long userId, EditRequestParser.Field field) {
        patch(userId, d -> d.setEditingField(field == null ? null : field.name()));
    }

    /**
     * Removes the draft. Called on completion — a draft's purpose ends the moment
     * {@code birth_data} exists — and by "forget me" (FR-028).
     */
    @Transactional
    public void deleteForUser(long userId) {
        drafts.deleteByUserId(userId);
    }

    // ---- internals -------------------------------------------------------

    private void patch(long userId, java.util.function.Consumer<OnboardingDraftEntity> change) {
        OnboardingDraftEntity draft =
                drafts.findByUserId(userId).orElseGet(() -> drafts.save(new OnboardingDraftEntity(userId)));
        change.accept(draft);
        drafts.save(draft);
    }

    private static CollectedDraft toValue(OnboardingDraftEntity e) {
        List<PlaceCandidate> candidates = e.getCandidatesJson() == null
                ? List.of()
                : PersistenceJson.mapper().readValue(e.getCandidatesJson(), CANDIDATE_LIST);
        return new CollectedDraft(
                Optional.ofNullable(e.getName()),
                Optional.ofNullable(e.getBirthDate()),
                Optional.ofNullable(e.getBirthTime()),
                Optional.ofNullable(e.getBirthTimeKnown()),
                Optional.ofNullable(e.getPlaceQuery()),
                candidates,
                Optional.ofNullable(e.getChosenCandidateId()),
                Optional.ofNullable(e.getEditingField()).map(EditRequestParser.Field::valueOf));
    }
}
