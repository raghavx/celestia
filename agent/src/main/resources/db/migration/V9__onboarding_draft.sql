-- SPEC-017 — answers collected but not yet confirmed. One row per user, created
-- when consent is recorded (FR-006) and deleted when onboarding completes or the
-- user is forgotten (FR-028).
--
-- WHY THIS IS NOT birth_data: that table's place_name, lat, lon, zone_id and
-- birth_utc are all NOT NULL, so a half-collected person cannot be represented in
-- it without making them nullable — which would weaken the one table every chart
-- is computed from in order to store a state nobody wants to keep. Keeping the two
-- apart keeps birth_data meaning "confirmed, complete, chartable" (research §3).
--
-- PII: name / birth date / birth time / place. Removed by "forget me" explicitly
-- in UserAccountService.forget; the FK cascade below is a safety net, not the
-- mechanism (the position SPEC-008 took for every other PII table).

CREATE TABLE onboarding_draft (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    user_id             BIGINT       NOT NULL,

    -- Every answer column is nullable: a draft is incomplete by definition.
    name                VARCHAR(120)     NULL,
    birth_date          DATE             NULL,
    -- NULL means "not asked yet" OR "asked and unknown"; birth_time_known
    -- disambiguates. An unknown time is a first-class answer, never a guess
    -- (FR-014).
    birth_time          TIME             NULL,
    birth_time_known    TINYINT(1)       NULL,

    -- What the user typed, before resolution.
    place_query         VARCHAR(255)     NULL,
    -- The ranked list actually offered. Kept so a selection resolves against what
    -- the user was shown rather than a list the provider might re-rank a minute
    -- later — and so a tapped row needs no provider call (FR-017).
    candidates_json     JSON             NULL,
    chosen_candidate_id VARCHAR(64)      NULL,

    -- Which single field a correction is re-asking (SPEC-017 FR-025). Null during
    -- first-time onboarding; set while a user is changing one detail, so the edit
    -- re-asks only that field and leaves the rest alone.
    editing_field       VARCHAR(16)      NULL,

    created_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uq_onboarding_draft_user UNIQUE (user_id),
    CONSTRAINT fk_onboarding_draft_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
