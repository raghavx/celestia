package com.celestia.agent.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * {@code onboarding_draft} — answers collected but not yet confirmed (SPEC-017,
 * data-model.md). One row per user.
 *
 * <p><b>Every answer column is nullable, and that is the whole reason this is not
 * {@code birth_data}</b>: that table's {@code place_name}, {@code lat},
 * {@code lon}, {@code zone_id} and {@code birth_utc} are all {@code NOT NULL}, so
 * a half-collected person cannot live in it without weakening the one table every
 * chart is computed from. Keeping them apart keeps {@code birth_data} meaning
 * <em>confirmed, complete, chartable</em>.
 *
 * <p><b>It holds personal data</b> — name, birth date, birth time, place — so it
 * is removed by "forget me" explicitly in {@code UserAccountService.forget}
 * (FR-028). The foreign key's cascade is a safety net, not the mechanism.
 *
 * <p>{@code candidatesJson} is {@code columnDefinition = "json"} rather than
 * {@code @Lob}: a {@code @Lob} String maps to 255 bytes on this driver, which
 * SPEC-012 discovered the hard way.
 */
@Entity
@Table(name = "onboarding_draft")
public class OnboardingDraftEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** PII. Width matches {@code birth_data.name}. */
    @Column(name = "name", length = 120)
    private String name;

    /** PII. */
    @Column(name = "birth_date")
    private LocalDate birthDate;

    /**
     * PII. Null means <em>not asked yet</em> or <em>asked and unknown</em>;
     * {@link #birthTimeKnown} is what tells the two apart (FR-014).
     */
    @Column(name = "birth_time")
    private LocalTime birthTime;

    /** Null = not asked. False = asked and genuinely unknown, never a guess. */
    @Column(name = "birth_time_known")
    private Boolean birthTimeKnown;

    /** PII. What the user typed, before resolution. */
    @Column(name = "place_query", length = 255)
    private String placeQuery;

    /**
     * The ranked list actually offered. Kept so a selection resolves against what
     * the user was <em>shown</em> rather than a list the provider might re-rank a
     * minute later — and so a tapped row costs no provider call (FR-017).
     */
    @Column(name = "candidates_json", columnDefinition = "json")
    private String candidatesJson;

    @Column(name = "chosen_candidate_id", length = 64)
    private String chosenCandidateId;

    /** Which field a correction is re-asking; null during first-time onboarding. */
    @Column(name = "editing_field", length = 16)
    private String editingField;

    protected OnboardingDraftEntity() {}

    public OnboardingDraftEntity(Long userId) {
        this.userId = userId;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public LocalTime getBirthTime() {
        return birthTime;
    }

    public void setBirthTime(LocalTime birthTime) {
        this.birthTime = birthTime;
    }

    public Boolean getBirthTimeKnown() {
        return birthTimeKnown;
    }

    public void setBirthTimeKnown(Boolean birthTimeKnown) {
        this.birthTimeKnown = birthTimeKnown;
    }

    public String getPlaceQuery() {
        return placeQuery;
    }

    public void setPlaceQuery(String placeQuery) {
        this.placeQuery = placeQuery;
    }

    public String getCandidatesJson() {
        return candidatesJson;
    }

    public void setCandidatesJson(String candidatesJson) {
        this.candidatesJson = candidatesJson;
    }

    public String getChosenCandidateId() {
        return chosenCandidateId;
    }

    public void setChosenCandidateId(String chosenCandidateId) {
        this.chosenCandidateId = chosenCandidateId;
    }

    public String getEditingField() {
        return editingField;
    }

    public void setEditingField(String editingField) {
        this.editingField = editingField;
    }
}
