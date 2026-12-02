package com.celestia.agent.onboarding;

import com.celestia.agent.onboarding.parse.EditRequestParser;
import com.celestia.agent.persistence.store.OnboardingDraftStore;
import com.celestia.geo.place.PlaceCandidate;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An in-memory {@link OnboardingDraftStore} for driving the flow through many
 * steps (SPEC-017 T022).
 *
 * <p>A fake rather than a mock on purpose: these tests walk a twelve-state machine
 * message by message, and stubbing each read of a growing draft would say more
 * about Mockito than about the flow. It also lets a test assert the thing SC-002
 * actually cares about — <b>whether a draft row exists at all</b>.
 */
public final class FakeOnboardingStore extends OnboardingDraftStore {

    private final Map<Long, OnboardingState> states = new HashMap<>();
    private final Map<Long, CollectedDraft> drafts = new HashMap<>();

    public FakeOnboardingStore() {
        super(null, null);
    }

    @Override
    public OnboardingState state(long userId) {
        return states.getOrDefault(userId, OnboardingState.NEW);
    }

    @Override
    public void state(long userId, OnboardingState next) {
        states.put(userId, next);
    }

    @Override
    public void createDraft(long userId) {
        drafts.putIfAbsent(userId, CollectedDraft.empty());
    }

    @Override
    public CollectedDraft draft(long userId) {
        return drafts.getOrDefault(userId, CollectedDraft.empty());
    }

    @Override
    public boolean hasDraft(long userId) {
        return drafts.containsKey(userId);
    }

    @Override
    public void putName(long userId, String name) {
        patch(userId, d -> d.withName(name));
    }

    @Override
    public void putBirthDate(long userId, LocalDate date) {
        patch(userId, d -> d.withBirthDate(date));
    }

    @Override
    public void putBirthTime(long userId, LocalTime time) {
        patch(userId, d -> d.withBirthTime(time));
    }

    @Override
    public void putPlace(long userId, String placeQuery, List<PlaceCandidate> candidates) {
        patch(userId, d -> d.withPlace(placeQuery, candidates));
    }

    @Override
    public void putChosenCandidate(long userId, String candidateId) {
        patch(userId, d -> d.withChosenCandidate(candidateId));
    }

    @Override
    public void putEditingField(long userId, EditRequestParser.Field field) {
        patch(userId, d -> d.withEditingField(field));
    }

    @Override
    public void deleteForUser(long userId) {
        drafts.remove(userId);
    }

    /** Whether any birth detail at all is held — what SC-002 asserts against. */
    public boolean holdsAnyBirthDetail(long userId) {
        CollectedDraft d = draft(userId);
        return d.name().isPresent()
                || d.birthDate().isPresent()
                || d.birthTime().isPresent()
                || d.birthTimeKnown().isPresent()
                || d.placeQuery().isPresent()
                || !d.candidates().isEmpty();
    }

    private void patch(long userId, java.util.function.UnaryOperator<CollectedDraft> change) {
        drafts.put(userId, change.apply(draft(userId)));
    }
}
