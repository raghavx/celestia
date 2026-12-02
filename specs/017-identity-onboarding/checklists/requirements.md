# Specification Quality Checklist: Identity & Onboarding

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-11-30
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

**Both opening questions are resolved.** 43 requirements, 16 criteria, 6
prioritised stories, no markers remaining.

**Added during `/speckit-plan` (2026-11-30): FR-032a.** Reading
`GuardedPipeline` for the dispatch design surfaced an obligation the spec had
missed — the self-harm support line is owed on an **onboarding** reply too. The
pipeline's own Javadoc states the principle ("owed on what the sender wrote and
not on what the gate decided"), and SPEC-011's review caught this exact defect
once already on the refusal path. Routing a message down a new path cannot
discharge a Constitution V obligation. SC-012 was extended to measure it.

**Q1 — the model on the onboarding path (2026-11-30).** Onboarding interprets
answers **deterministically, with no chat model anywhere on the path** (FR-033,
FR-031, FR-010). Three consequences, all of which remove work:

- **No constitution amendment, no ADR, no ArchUnit change.** Constitution V's
  enforced bullet is satisfied by there being no code path to a model at all, and
  Constitution VI's structured-output clause is *unused rather than violated* —
  it limits a model's role in these flows without requiring one. The distinction
  between "permits and limits" and "requires" is the whole of this decision.
- **SPEC-011's topic gate is not on this path**, because it stands before the
  model is invoked. Its fail-closed rule (FR-009), which would have refused every
  onboarding answer ever typed, never applies. The injection and jailbreak checks
  still run (FR-032).
- **SC-011 became mechanically assertable**: zero model invocations across the
  onboarding corpus, the same shape of property SPEC-011 proved for refusals.

**Q2 — the live place lookup (2026-11-30).** **In scope here** (FR-016a–f,
SC-014 to SC-016) — and it always was. The question was put as though the
provider were unchosen and the adapter unassigned; checking the record corrected
both. **ADR-0013 was accepted 2026-09-10**, and its consequences defer the HTTP
adapter "to its consumer (SPEC-009 channel / **SPEC-010 onboarding**)" — SPEC-010
onboarding being this feature under its pre-renumbering name, which is why the
reference went untracked while three specs shipped. The same note also assigns
the interactive-list disambiguation here (FR-019). The cost of the stale pointer
is already on the record: T041 ran against coordinates typed in by hand.

Two obligations neither SPEC-007 nor ADR-0013 reconciled are genuinely new:
**what may be sent** (FR-016c, the place text alone — the provider is a
processor) and **whether the licence permits the cache as built** (FR-016f —
ADR-0013 named "ToS and caching constraints" as this option's cost, then made the
cache required, and never recorded the two being checked against each other).

**Discovered while resolving Q1, and now FR-034**: SPEC-012 FR-001 requires the
entitlement check to run "before anything else in the reply path", which would
make onboarding unreachable — every stranger would receive the fixed not-open
message instead of a first question. FR-034 amends that to *before anything that
answers*, with FR-035 and FR-036 bounding what an unentitled sender can spend (no
turn permit, no chart before completion). Entitlement governs whether a question
is answered, never whether a person may be known.

**One dependency is procurement, not specification.** An API key per
environment, which ADR-0013 already lists as a consequence of the provider
choice. **SC-001, SC-014 and SC-016 cannot be met until it exists**; every other
criterion, and the whole adapter, is buildable and testable against fixtures
first. Recorded in Dependencies with a named owner rather than softened in the
criteria — amending SC-001 to something a fixture could satisfy would make it
pass and the product not work.

Five facts were checked against the code while writing, and are stated in the
spec rather than assumed:

- `app_user` already carries `consent_at` and `onboarding_state`; the column
  exists with a default of `NEW` and **nothing reads it**. This feature defines
  the states.
- Sending an interactive list is built (`OutboundMessage.InteractiveListMessage`);
  **receiving a tapped row is not** — inbound content is text or unsupported, so
  FR-019 needs the channel extended.
- The hard delete already removes `birth_data`, so FR-028's work is the partial
  onboarding and the stored position, not the finished row.
- The two ArchUnit single-path rules name `GuardedPipeline` and `OwnerAnswerer`
  and match on the *call*, not the import — which is what made FR-033 a real
  decision rather than a stylistic one.
- `geocode_cache` has a unique key on the normalised query and **no expiry
  column**, which is what makes FR-016f a question to settle before the adapter
  ships rather than after.
- **ADR-0013 is accepted, not open** — the provider was chosen on 2026-09-10 and
  the adapter deferred to "SPEC-010 onboarding", i.e. here. Worth noting because
  the roadmap's own renumbering table (onboarding 010 → 017) is the only thing
  connecting the two, and PROJECT_PLAN's Stage C line for SPEC-017 does not
  mention the adapter at all.
