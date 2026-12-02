# Phase 1 — Data Model: Identity & Onboarding

**Feature**: [spec.md](spec.md) · **Research**: [research.md](research.md)

What this feature adds is **one table and one closed enum**. Everything else it
touches already exists and is written to, not reshaped.

---

## The state machine

`app_user.onboarding_state` — the column exists from SPEC-008's `V1__identity.sql`
as `VARCHAR(32) NOT NULL DEFAULT 'NEW'`, and **nothing has ever read it**. This
feature makes it a closed set.

| State | Meaning | Next question |
|---|---|---|
| `NEW` | created on first contact; nothing asked yet | consent |
| `AWAITING_CONSENT` | consent asked, not answered | — (waiting) |
| `DECLINED` | consent refused; terminal until the user reopens it | none (FR-007) |
| `AWAITING_NAME` | consented; name asked | name |
| `AWAITING_BIRTH_DATE` | name held | date |
| `AWAITING_BIRTH_TIME` | date held | time, or "don't know" |
| `AWAITING_BIRTH_PLACE` | time held or known-unknown | place |
| `AWAITING_PLACE_CHOICE` | several candidates offered | a selection |
| `AWAITING_CONFIRMATION` | everything held, read back | yes / no |
| `ONBOARDED` | `birth_data` written, chart computed | none — terminal |
| `AWAITING_EDIT_VALUE` | a correction in progress, one named field | that field |
| `AWAITING_EDIT_CONFIRMATION` | the correction read back | yes / no |

### Transitions

```text
NEW ──first message──> AWAITING_CONSENT
AWAITING_CONSENT ──yes──> AWAITING_NAME
AWAITING_CONSENT ──no───> DECLINED
DECLINED ──user reopens──> AWAITING_CONSENT                          (FR-007)

AWAITING_NAME ──valid──> AWAITING_BIRTH_DATE
AWAITING_BIRTH_DATE ──valid──> AWAITING_BIRTH_TIME
AWAITING_BIRTH_TIME ──valid or unknown──> AWAITING_BIRTH_PLACE
AWAITING_BIRTH_PLACE ──one candidate────> AWAITING_CONFIRMATION
AWAITING_BIRTH_PLACE ──many candidates──> AWAITING_PLACE_CHOICE
AWAITING_PLACE_CHOICE ──selection──────> AWAITING_CONFIRMATION
AWAITING_CONFIRMATION ──yes──> ONBOARDED           (writes birth_data + chart)
AWAITING_CONFIRMATION ──no───> AWAITING_NAME       (start the four again)

ONBOARDED ──"change my birth time"──> AWAITING_EDIT_VALUE
AWAITING_EDIT_VALUE ──valid──> AWAITING_EDIT_CONFIRMATION
AWAITING_EDIT_CONFIRMATION ──yes──> ONBOARDED      (updates + invalidates cache)
AWAITING_EDIT_CONFIRMATION ──no───> ONBOARDED      (abandoned: nothing changes)

ANY ──unparseable / invalid answer──> same state   (FR-012: a named re-ask)
ANY ──"forget me"──> row deleted, state gone       (FR-028)
```

**Two properties the table is designed to make structural**, not promised:

- **Every unparseable answer is a self-loop.** The state advances only on a value
  that has passed validation, so FR-012's "leaves the state unchanged" is the
  default rather than something each branch has to remember.
- **An abandoned flow needs no timer.** State is durable and terminal states are
  the only ones with no next question, so "resume where it stopped" (FR-002,
  SC-008) is a read, not a recovery procedure.

**Where the multi-field shortcut fits** (FR-015): a message answering several
fields at once is parsed field by field; each field that parses *and* validates is
stored, and the state jumps to the first still-empty field. The jump is computed
from the draft, never from how many fields the message appeared to contain — so a
message that supplies date and place but not time lands on `AWAITING_BIRTH_TIME`.

---

## New table: `onboarding_draft`

Flyway `V9__onboarding_draft.sql`. One row per user, created when consent is
recorded and deleted when onboarding completes or the user is forgotten.

| Column | Type | Null | Notes |
|---|---|---|---|
| `id` | `BIGINT` auto | no | |
| `user_id` | `BIGINT` | no | `UNIQUE`, FK → `app_user(id)` `ON DELETE CASCADE` |
| `name` | `VARCHAR(120)` | **yes** | matches `birth_data.name`'s width |
| `birth_date` | `DATE` | **yes** | |
| `birth_time` | `TIME` | **yes** | null when unknown *or* not yet asked — `birth_time_known` disambiguates |
| `birth_time_known` | `TINYINT(1)` | **yes** | null = not asked; 0 = asked and unknown (FR-014) |
| `place_query` | `VARCHAR(255)` | **yes** | what the user typed, before resolution |
| `candidates_json` | `JSON` | **yes** | the ranked list offered, so a selection can be resolved against what was actually shown |
| `chosen_candidate_id` | `VARCHAR(64)` | **yes** | `PlaceCandidate.id` of the selection |
| `created_at` / `updated_at` | `TIMESTAMP` | no | as every other table here |

**Why every answer column is nullable**: a draft is by definition incomplete.
This is the whole reason it is not `birth_data`, whose `place_name`, `lat`, `lon`,
`zone_id` and `birth_utc` are all `NOT NULL` (research §3). Keeping the two apart
keeps `birth_data` meaning *confirmed, complete, chartable*.

**Why `candidates_json` is kept rather than re-queried**: a selection must resolve
against the list the user was shown, not against a list the provider might rank
differently a minute later. It also means a tapped row needs no provider call.

**PII, and therefore deletion**: `name`, `birth_date`, `birth_time` and
`place_query` are personal data under Constitution VII. The `ON DELETE CASCADE`
makes the row follow the user, and `UserAccountService.forget` deletes it
explicitly as well (FR-028) — a cascade is a safety net, not the mechanism, which
is the position SPEC-008 took for every other PII table.

---

## Existing tables this feature writes

| Table | What changes | Requirement |
|---|---|---|
| `app_user` | `onboarding_state` becomes meaningful; `consent_at` is written once | FR-005, FR-008 |
| `birth_data` | **one row written on confirmation**, updated on a confirmed edit | FR-022, FR-025 |
| `chart_cache` / derived | **invalidated** when a confirmed edit supersedes a value | FR-026 |
| `geocode_cache` | populated by the lookup; already exists, no schema change | FR-016d |

**Nothing is added to `birth_data`.** Every column onboarding needs is already
there, including `birth_time_known`, `stated_zone_id`, `geocode_source`,
`offset_applied`, `tzdb_version` and `tz_boundary_version` — SPEC-007's
`ResolvedBirth` is what fills them (its FR-012), and onboarding's job is to hand
it a chosen candidate and a local date-time.

**`consent_at` is written once and never overwritten** (FR-008).
`UserAccountService.recordConsent` already implements this as a conditional
`UPDATE … WHERE consent_at IS NULL`, so it cannot be clobbered by a later message
— the mechanism exists and is reused.

---

## Entities, mapped to the spec

| Spec entity | Where it lives |
|---|---|
| **User** | `app_user` (exists) |
| **Consent record** | `app_user.consent_at` (exists) |
| **Onboarding position** | `app_user.onboarding_state`, typed by `OnboardingState` |
| **Collected answer** | a column on `onboarding_draft` |
| **Birth data** | `birth_data` (exists, unchanged) |
| **Place candidate** | `geo.place.PlaceCandidate` (exists); the offered list in `candidates_json` |

---

## Validation rules

Applied **after** parsing and **before** the state advances (FR-011) — parsing
proposes, validation decides.

| Field | Rule | On failure |
|---|---|---|
| name | non-blank; ≤ 120 chars after trim | re-ask, state unchanged |
| birth date | a real calendar date; **not in the future**; not more than 120 years before the reference date | re-ask naming the problem |
| birth date | two valid readings of a numeric form | **ask which** (FR-013), state unchanged |
| birth time | within a day; `midnight` is ambiguous | ask which (FR-013) |
| birth time | explicitly unknown | accept, record `birth_time_known = 0`, state advances (FR-014) |
| place query | non-blank; ≤ 255 chars | re-ask |
| place selection | must match an id in `candidates_json` | re-ask with the list again |
| confirmation | an explicit yes or no; **silence is never consent** | re-ask (FR-021) |

The reference date is an **explicit parameter**, not a clock read, so the parsers
and validators stay pure (research §1, §6) and "not in the future" is testable
without freezing time.

---

## Order of operations in the reply path

The amended order, with the new steps marked. Everything from step 2 on is
`GuardedReplyHandler` as it stands today.

```text
0. hostile check    NEW  REFUSED_HOSTILE (injection or oversize) → refuse.   FR-032
0a. self-harm       NEW  derive the signal from what the sender wrote.       FR-032a
1. onboarding?      NEW  state != ONBOARDED → the FSM, then return.
                         No permit, no model, no chart, no turn record.
                         FR-034, FR-035, FR-036
2. entitlement           denied → NOT_OPEN_YET                      (unchanged)
3. non-text              → TEXT_ONLY                                (unchanged)
4. turn permit           a turn begins here                         (unchanged)
5. pre-fetch             chart + running dasha                      (unchanged)
6. gate                  recorded for the operator                  (unchanged)
7. pipeline              gate, answerer, output stage               (unchanged)
8. clamp                 the channel budget                         (unchanged)
9. turn record           everything from step 4 on                  (unchanged)
```

**Why step 1 precedes step 2.** SPEC-012 FR-001 put entitlement "before anything
else in the reply path" and `GuardedReplyHandler.reply` returns `NOT_OPEN_YET` at
step 1 for any non-allow-listed number. Left as-is, onboarding is unreachable by
construction. FR-034 amends it to *before anything that answers* — entitlement
decides whether a question is answered, never whether a person may be known.

**Why an onboarding reply writes no turn record.** A turn begins at the permit
(SPEC-012 FR-010c) and onboarding takes none. Onboarding steps are **counted**
instead, on the existing `celestia.agent.turned_away` pattern — a new
`celestia.agent.onboarding` counter tagged by state — so the flow is observable
without inventing a second record type for something that is not a turn.

---

## Deletion and retention

| Row | On "forget me" | On completion |
|---|---|---|
| `onboarding_draft` | deleted explicitly, plus FK cascade | **deleted** — the draft's purpose ends when `birth_data` exists |
| `app_user.onboarding_state` | reset with the anonymised row, carrying no residue of what was collected (FR-028, SC-010) | set to `ONBOARDED` |
| `birth_data` | already deleted by `UserAccountService.forget` | written |
| `geocode_cache` | **not** deleted — keyed on a normalised place name, holds nothing about who asked | unchanged |

**`geocode_cache` is deliberately exempt**, and the reason is worth stating: its
rows are place names and coordinates with no `user_id` and no link to a person.
Deleting them on a "forget me" would remove public geographic facts, not personal
data, and would make the next user pay for the same lookup. This matches the
exemption ADR-0016 already grants rows that are not personal data.

**No new retention policy.** A draft is deleted on completion, so there is nothing
to age out; an abandoned draft persists on purpose, because SC-008 requires a
week-old flow to resume. Purging abandoned drafts on age is **not** in scope, and
is noted here so a later reader sees it was considered rather than missed.
