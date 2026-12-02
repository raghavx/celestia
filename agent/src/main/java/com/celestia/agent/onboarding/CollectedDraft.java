package com.celestia.agent.onboarding;

import com.celestia.agent.onboarding.parse.EditRequestParser;
import com.celestia.geo.place.PlaceCandidate;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

/**
 * What has been collected so far, as the flow sees it (SPEC-017, data-model.md
 * "Collected answer").
 *
 * <p>Every field is optional because a draft is incomplete by definition — which
 * is why it is not {@code birth_data}. The flow asks for the first field that is
 * still empty, computed from <em>this</em> rather than from how many fields a
 * message appeared to contain (FR-015).
 *
 * @param name the user's name
 * @param birthDate the birth date
 * @param birthTime the birth time, absent when unknown <em>or</em> not yet asked
 * @param birthTimeKnown absent until the question has been answered at all;
 *     {@code false} when the user said they do not know, which is a first-class
 *     answer and never a guess (FR-014)
 * @param placeQuery what the user typed for the place
 * @param candidates the ranked list actually offered, so a selection resolves
 *     against what was shown (FR-017)
 * @param chosenCandidateId the selection
 * @param editingField which single field a correction is re-asking; empty during
 *     first-time onboarding (FR-025)
 */
public record CollectedDraft(
        Optional<String> name,
        Optional<LocalDate> birthDate,
        Optional<LocalTime> birthTime,
        Optional<Boolean> birthTimeKnown,
        Optional<String> placeQuery,
        List<PlaceCandidate> candidates,
        Optional<String> chosenCandidateId,
        Optional<EditRequestParser.Field> editingField) {

    public CollectedDraft {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    /** An untouched draft — what a user has the moment they consent. */
    public static CollectedDraft empty() {
        return new CollectedDraft(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty());
    }

    /**
     * Whether the time question has been answered at all — distinguishing
     * "not asked" from "asked and unknown", which the two nullable columns
     * together encode.
     */
    public boolean timeAnswered() {
        return birthTimeKnown.isPresent();
    }

    /** The chosen place, when one has been selected and is still in the offered list. */
    public Optional<PlaceCandidate> chosenCandidate() {
        return chosenCandidateId.flatMap(id ->
                candidates.stream().filter(c -> c.id().equals(id)).findFirst());
    }

    // ---- copies -------------------------------------------------------
    // One field at a time, because that is how a conversation collects them and
    // how a correction changes them. Spelling out an eight-argument constructor
    // at every call site is how a field gets silently dropped.

    public CollectedDraft withName(String value) {
        return new CollectedDraft(Optional.of(value), birthDate, birthTime, birthTimeKnown,
                placeQuery, candidates, chosenCandidateId, editingField);
    }

    public CollectedDraft withBirthDate(LocalDate value) {
        return new CollectedDraft(name, Optional.of(value), birthTime, birthTimeKnown,
                placeQuery, candidates, chosenCandidateId, editingField);
    }

    /** A null time means the user said they do not know (FR-014), never a guess. */
    public CollectedDraft withBirthTime(LocalTime value) {
        return new CollectedDraft(name, birthDate, Optional.ofNullable(value), Optional.of(value != null),
                placeQuery, candidates, chosenCandidateId, editingField);
    }

    /** A new place answer clears any previous selection: the list has changed. */
    public CollectedDraft withPlace(String query, List<PlaceCandidate> offered) {
        return new CollectedDraft(name, birthDate, birthTime, birthTimeKnown,
                Optional.of(query), offered, Optional.empty(), editingField);
    }

    public CollectedDraft withChosenCandidate(String id) {
        return new CollectedDraft(name, birthDate, birthTime, birthTimeKnown,
                placeQuery, candidates, Optional.of(id), editingField);
    }

    public CollectedDraft withEditingField(EditRequestParser.Field field) {
        return new CollectedDraft(name, birthDate, birthTime, birthTimeKnown,
                placeQuery, candidates, chosenCandidateId, Optional.ofNullable(field));
    }

    /** Whether every field needed to write {@code birth_data} is present. */
    public boolean isComplete() {
        return name.isPresent()
                && birthDate.isPresent()
                && timeAnswered()
                && chosenCandidate().isPresent();
    }
}
