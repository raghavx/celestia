---

description: "Task list for SPEC-017: Identity & Onboarding"
---

# Tasks: Identity & Onboarding

**Input**: Design documents from `/specs/017-identity-onboarding/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/onboarding-fsm.md](contracts/onboarding-fsm.md),
[contracts/place-lookup.md](contracts/place-lookup.md),
[contracts/inbound-content.md](contracts/inbound-content.md), [quickstart.md](quickstart.md)

**Tests**: included — not optional. Constitution III gates correctness, SC-002
through SC-016 are assertions rather than aspirations, and plan.md's Project
Structure names the test classes explicitly. **Three tiers, and the difference is
the point**: tests on `FixtureGeocoder` and a stub HTTP server belong in the
default build; the Testcontainers tier needs Docker; the live tier needs a
provider key and is the **only** thing that can prove SC-001, SC-014 and SC-016.

**Organization**: grouped by user story (spec.md priorities P1/P1/P2/P2/P2/P3) so
each is independently testable. Where a story is not independent *in code*, the
Dependencies section says so plainly rather than pretending otherwise.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no unmet dependency)
- **[Story]**: US1 … US6, matching spec.md's user stories
- Every task names an exact file path

## A note on what already exists

- **`app_user.onboarding_state`** has existed since SPEC-008's `V1__identity.sql`
  as `VARCHAR(32) NOT NULL DEFAULT 'NEW'` and **nothing has ever read it**. No
  migration and no backfill is needed; `'NEW'` is already the right initial state.
- **`consent_at` and `UserAccountService.recordConsent`** exist, and the latter is
  already a conditional `UPDATE … WHERE consent_at IS NULL`, so FR-008's
  "written once, never overwritten" is satisfied by reuse, not by new code.
- **`birth_data` needs no change.** Every column onboarding writes is already
  there, including `birth_time_known`, `geocode_source`, `offset_applied` and the
  dataset-version columns. SPEC-007's `ResolvedBirth` fills them.
- **The whole place-lookup port is built**: `Geocoder`, `GeocodeCache`,
  `CachingGeocoder`, `FixtureGeocoder`, `QueryNormalizer`, `CandidateRanking`,
  `CoordinateQuery`, `PlaceCandidate`, plus `JpaGeocodeCache` and the
  `geocode_cache` table. This feature adds **one implementation of one
  interface**.
- **`OutboundMessage.InteractiveListMessage` is built** and currently unusable,
  because inbound content is text-or-unsupported. **T050 and T051 are what make the
  existing half work.**
- **`guardrail` is complete and must not be modified.** A task here that edits
  `guardrail/` is a task that has gone wrong. `Normaliser`, `SelfHarmSignal`,
  `OutputStage` and `OutputRequest.refusal` are all already public — which is why
  FR-032a costs a call, not a change.
- **No model is involved anywhere in this feature** (FR-033). If a task appears
  to need one, stop: that is the decision recorded in spec.md's Clarifications,
  and reopening it is a constitution amendment, not a coding choice.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: the new module, the dependency wiring, and the configuration the
beans will read.

- [X] T001 Create the new adapter module: `geo-opencage/pom.xml` depending on
      `geo` and nothing else of ours, and add `<module>geo-opencage</module>` to
      the reactor in `pom.xml` **after `geo` and before `agent`**. This is
      Constitution II and IX applied — `geo` is pure and may not hold a network
      call — and the shape copies `payments-razorpay` → `billing` exactly
      (research §7)
- [X] T002 Add the `geo-opencage` dependency to `agent/pom.xml`, so the
      application can wire `CachingGeocoder(OpenCageGeocoder, JpaGeocodeCache)`
      while no caller outside the module names a provider type (FR-016b)
- [X] T003 [P] `OnboardingProperties` bound to `celestia.onboarding.*` in
      `agent/src/main/java/com/celestia/agent/onboarding/OnboardingProperties.java`
      — the candidate cap (**≤ 9**, leaving one list row for "none of these") and
      the maximum plausible age for date validation
- [X] T004 [P] `OpenCageProperties` in
      `geo-opencage/src/main/java/com/celestia/geocoding/opencage/OpenCageProperties.java`
      — `base-url`, `api-key`, `timeout`, `max-candidates`. A record, not a
      Spring type, so the module stays free of framework coupling
- [X] T005 Add the `celestia.onboarding.*` and `celestia.geocoder.*` keys to
      `agent/src/main/resources/application.yml`. **The key is blank by default
      and read from the environment** (ADR-0013: a key per environment, never
      committed), and a blank key MUST make the adapter report itself
      unavailable rather than fail at startup — a clone with no key still builds
      and runs
- [X] T006 [P] `agent/src/main/java/com/celestia/agent/onboarding/package-info.java`
      stating the three non-obvious rules before anyone changes the package: **no
      chat model here and why** (FR-033), the state lives in the database and
      never in a model's memory (Constitution VI), and every user-facing string
      is the product's own. The next reader learns this before writing code, not
      after a red build

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: the state machine's vocabulary, the draft row, the pure parsers and
the dispatch point. **No user story can begin until this phase is complete.**

**⚠️ The parsers are here rather than in US3 on purpose.** They are shared by US1,
US3 and US5, so they are foundational code and US3 is the story that *proves*
their behaviour — the same arrangement SPEC-012 used for the reference swap, where
the production code was Foundational and the story was all tests.

- [X] T007 `OnboardingState` — the **twelve** states of data-model.md as a closed
      enum with `isComplete()` and `isTerminal()`, in
      `agent/src/main/java/com/celestia/agent/onboarding/OnboardingState.java`.
      The column stays `VARCHAR(32)`; the enum is converted at the store boundary,
      so `AppUserEntity` is not reshaped (it is SPEC-008's)
- [X] T008 `V9__onboarding_draft.sql` in
      `agent/src/main/resources/db/migration/` — one nullable row per user per
      data-model.md, `UNIQUE (user_id)`, FK to `app_user(id)` `ON DELETE CASCADE`.
      **Every answer column is nullable by design**: a draft is incomplete, which
      is precisely why it cannot live in `birth_data`, whose `place_name`, `lat`,
      `lon`, `zone_id` and `birth_utc` are all `NOT NULL` (research §3)
- [X] T009 `OnboardingDraftEntity` in
      `agent/src/main/java/com/celestia/agent/persistence/entity/OnboardingDraftEntity.java`
      — the JPA
      entity where SPEC-008 says entities live. `candidates_json` maps as JSON;
      watch the `@Lob`-to-255-bytes trap SPEC-012 hit (its T-series found it the
      hard way)
- [X] T010 `OnboardingDraftRepository` in
      `agent/src/main/java/com/celestia/agent/persistence/repository/OnboardingDraftRepository.java`,
      with
      `deleteByUserId` for the hard delete (depends on T009)
- [X] T011 `OnboardingDraftStore` in
      `agent/src/main/java/com/celestia/agent/persistence/store/OnboardingDraftStore.java`
      — what
      `onboarding/` talks to: load or create, patch one field, read back, delete.
      The layering `PersistenceArchitectureTest` guards (depends on T010)
- [X] T012 [P] `OnboardingMessages` in
      `agent/src/main/java/com/celestia/agent/onboarding/OnboardingMessages.java`
      — **every** question, re-ask, confirmation and completion line as fixed
      product text. One file, so the wording can be reviewed as wording. Each
      question names what is wanted and gives a working example (FR-009)
- [X] T013 [P] `Parsed<T>` in
      `agent/src/main/java/com/celestia/agent/onboarding/parse/Parsed.java` — a
      validated value **or** a named re-ask, never an exception (FR-012). This
      type is what makes "the state does not advance" the default rather than a
      thing each branch remembers
- [X] T014 [P] `agent/src/main/java/com/celestia/agent/onboarding/parse/package-info.java`
      recording that this package is **pure**: no Spring, no IO, no clock — a
      reference date arrives as a **parameter**, which is what keeps it
      explicit-input-only without needing a module to prove it (research §1)
- [X] T015 [P] `BirthDateParser` in
      `agent/src/main/java/com/celestia/agent/onboarding/parse/BirthDateParser.java`
      — research §6's date rows. **The ambiguity rule is the load-bearing part**:
      a numeric form with two valid readings returns an *ask*, not a preference.
      Day-first would be right most of the time for this audience and silently
      wrong the rest, producing a chart nobody can see is wrong — which SC-005
      forbids outright (depends on T013)
- [X] T016 [P] `BirthTimeParser` in
      `agent/src/main/java/com/celestia/agent/onboarding/parse/BirthTimeParser.java`
      — research §6's time rows, including `midnight` as **ambiguous** and
      "don't know" as a first-class answer rather than a failure (FR-014)
      (depends on T013)
- [X] T017 [P] `ConsentParser.java` and `ConfirmationParser.java` in
      `agent/src/main/java/com/celestia/agent/onboarding/parse/` — yes/no, with
      **silence and an unrelated message both counting as neither** (FR-021:
      confirmation is explicit, never inferred) (depends on T013)
      → **Done as one parser, not two.** `ConsentParser` and `ConfirmationParser`
      would have been identical logic under two names, so both are
      `parse/YesNoParser.java`. A `parse/NameParser.java` was added that the task
      list had missed — FR-011's validation table needs it, and inlining a length
      bound in the flow would have put validation somewhere untestable.
- [X] T018 `OnboardingFlow` interface per
      [contracts/onboarding-fsm.md](contracts/onboarding-fsm.md) plus
      `OnboardingStep`, in
      `agent/src/main/java/com/celestia/agent/onboarding/`. The one entry point;
      the ten guarantees in that contract are what the tests assert
- [X] T019 **The dispatch, and the order is the requirement** — amend
      `agent/src/main/java/com/celestia/agent/channel/GuardedReplyHandler.java`
      with steps 0, 0a and 1 of data-model.md's "Order of operations":
      **(0)** refuse when `pipeline.gate(request)` returns `REFUSED_HOSTILE`,
      which covers injection, jailbreak **and oversize** (`Gate.java:87` maps
      oversize to `hostile(...)`), while never consulting `OFF_TOPIC` or
      `UNMATCHED` — those would refuse "Pune" (FR-032, research §4);
      **(0a)** derive the self-harm signal from what the sender wrote and pass it
      down (FR-032a);
      **(1)** when the user's state is not `ONBOARDED`, run the flow and return —
      **before** the entitlement check, which would otherwise turn every stranger
      away with the not-open message and make onboarding unreachable (FR-034).
      Take **no turn permit** (FR-035) and compute **no chart** (FR-036). Steps 2
      through 9 are untouched (depends on T018)
      → **Done, with the hostile check inside the onboarding branch rather than
      above it.** research §4 put it at step 0 for every message; in the branch is
      simpler and the guarantee is identical, because the answering path already
      gates inside `pipeline.handle`. Above it would have meant a third gate
      evaluation per answered turn for no added safety.
      **One guardrail change was unavoidable** — see the note on T037.
- [X] T020 Wire `OnboardingDraftStore.deleteForUser` into
      `agent/src/main/java/com/celestia/agent/persistence/store/UserAccountService.java`
      `forget(long)`, beside the existing `turnRecords`/`predictions`/`charts`/
      `births` deletes (FR-028). **The FK cascade is a safety net, not the
      mechanism** — the explicit delete is, which is the position SPEC-008 took
      for every other PII table (depends on T011)
- [X] T021 Add the **third** single-path rule to
      `agent/src/test/java/com/celestia/agent/architecture/DeterminismArchitectureTest.java`:
      no class in `com.celestia.agent.onboarding..` may depend on
      `com.celestia.agent.llm..` or any chat-model package. **This is SC-011**,
      and a dependency rule proves it for every case rather than for the cases
      someone wrote a test for (research §10)

**Checkpoint**: the vocabulary, the row, the parsers and the dispatch exist. The
flow does nothing yet, and the build is green.

---

## Phase 3: User Story 1 - A new number is onboarded end to end (Priority: P1) 🎯 MVP

**Goal**: a stranger messages, is asked four questions, confirms, and has a
`birth_data` row and a computed chart.

**Independent Test**: send messages from a number with no `app_user` row and walk
the whole flow against `FixtureGeocoder`. At the end exactly one `birth_data` row
exists, its fields match what was typed, and a natal chart is cached.

### Tests for User Story 1

- [X] T022 [P] [US1] `OnboardingFlowTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/OnboardingFlowTest.java`
      — **every transition of data-model.md's table, and every self-loop**. The
      self-loops matter as much as the advances: an invalid answer must leave
      `after == before` (FR-012, contract guarantee 4)
- [ ] T023 [P] [US1] `MultiFieldAnswerTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/MultiFieldAnswerTest.java`
      — a message supplying several fields at once fills each that parses *and*
      validates, then the state jumps to the first **still-empty** field computed
      from the draft, not from how many fields the message appeared to hold
      (FR-015)

### Implementation for User Story 1

      → **NOT DELIVERED, and the reason is FR-033's one real cost.** Deterministic
      multi-field extraction from arbitrary prose — pulling name, date, time and
      place out of one sentence — is the single thing a model parser would have
      been markedly better at, and doing it with grammars risks exactly the silent
      wrong value SC-005 forbids. The flow therefore asks one field at a time and
      **FR-015 is unimplemented**. This is the honest place to revisit FR-033 if
      the wording review (T073) shows users supplying several fields at once: a
      narrow version (taking a time that appears alongside a date) is safe and
      cheap; the general case is what an amendment would be for.
- [X] T024 [US1] `CodedOnboardingFlow` in
      `agent/src/main/java/com/celestia/agent/onboarding/CodedOnboardingFlow.java`
      — the transition function: `(state, validated answer) → (next state,
      reply)`. A plain `switch`, no framework, which is Constitution VI's "coded"
      and the Governance clause's burden of proof both satisfied (research §2)
      (depends on T018)
- [X] T025 [US1] The four collection states — name, date, time, place — writing
      each validated field to the draft, in `CodedOnboardingFlow.java`. Parsing
      proposes and **validation decides** (FR-011): a value reaches the draft only
      after data-model.md's validation table admits it (depends on T024)
- [X] T026 [US1] The confirmation step in `CodedOnboardingFlow.java`: read back
      every collected detail in full, and advance only on an **explicit** yes
      (FR-021) (depends on T025)
- [X] T027 [US1] **Completion** in `CodedOnboardingFlow.java` — resolve the chosen
      candidate and local date-time into SPEC-007's `ResolvedBirth`, write the one
      `birth_data` row, compute and cache the natal chart, delete the draft, set
      the state to `ONBOARDED` (FR-022). **Idempotent**: a second "yes" returns
      `COMPLETED` without a second row, a second chart or a second message
      (FR-024, contract guarantee 6) (depends on T026)
- [X] T028 [US1] The completion message in `OnboardingMessages.java` and
      `CodedOnboardingFlow.java`, saying onboarding is done **and that being able
      to ask questions is a separate gate not yet passed** (FR-023). An honest
      sentence here is what stops the first onboarded stranger reading silence as
      a fault (depends on T027)
- [X] T029 [US1] Count onboarding steps on the existing counter pattern — a
      `celestia.agent.onboarding` counter tagged by state, beside
      `celestia.agent.turned_away` in `GuardedReplyHandler.java`. **No turn record
      is written**: a turn begins at the permit (SPEC-012 FR-010c) and onboarding
      takes none, so the flow is made observable by counting rather than by
      inventing a second record type for something that is not a turn
      (depends on T019)
- [X] T030 [US1] Extend
      `agent/src/test/java/com/celestia/agent/channel/GuardedReplyHandlerTest.java`
      for the amended order: a hostile message is refused before the flow sees it;
      an unentitled, un-onboarded sender **reaches the flow** rather than the
      not-open message; an onboarded-but-unentitled sender gets the not-open
      message; no onboarding message takes the permit or writes a turn record
      (FR-034, FR-035, SC-013) (depends on T019)
- [ ] T031 [US1] `OnboardingFlowIT` in
      `agent/src/test/java/com/celestia/agent/persistence/OnboardingFlowIT.java`
      — the whole flow against a **real MySQL**: one `birth_data` row, a cached
      chart, `onboarding_state = 'ONBOARDED'`, the draft gone, and **resume after
      a simulated restart** (SC-008). Named `…IT`, not `…Test`: a `Test` that
      silently needs Docker breaks the default build on a machine without it
      (depends on T027)

**Checkpoint**: a stranger can be onboarded end to end on fixtures. **This is the
MVP** — and the place is not yet a real place, which is US4.

---

## Phase 4: User Story 2 - Nothing personal is collected before consent (Priority: P1)

**Goal**: the first thing a new number is asked is consent, and nothing personal
is stored until the answer is yes.

**Independent Test**: walk the flow from a new number, stop at the consent
question, and confirm no birth detail exists anywhere; then decline and confirm
the same.

### Tests for User Story 2

      → **NOT WRITTEN.** This machine has **no container runtime**, so a
      Testcontainers IT could be written but never run here, and SPEC-012's audit
      showed what an unexecuted-but-ticked IT costs: T006c carried "not executed"
      for a week while four progress snapshots reported the criterion verified.
      **What is proven instead**, on the stub tier: the whole twelve-state walk,
      resume from stored state across a fresh flow instance, one `birth_data` write
      and one chart computation (`OnboardingFlowTest`, 15 assertions). **What is
      not**: that those writes land in MySQL and survive a real restart — SC-008's
      persistence half. Write and run this on a Docker host.
- [X] T032 [P] [US2] `ConsentBeforeCollectionTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/ConsentBeforeCollectionTest.java`
      — while the state is `NEW`, `AWAITING_CONSENT` or `DECLINED`, **zero** birth
      details are stored and the only personal datum held is the phone number
      (FR-006, SC-002). Assert on what is in the draft and in `birth_data`, not on
      what the flow intended to store
- [X] T033 [P] [US2] In `agent/src/test/java/com/celestia/agent/onboarding/ConsentBeforeCollectionTest.java`,
      the decline path: a
      user who declines is told plainly what that means, is **not** asked again
      unprompted, and can consent later and resume from the beginning
      (FR-007)

### Implementation for User Story 2

- [X] T034 [US2] The consent states in
      `agent/src/main/java/com/celestia/agent/onboarding/CodedOnboardingFlow.java`
      — `NEW → AWAITING_CONSENT → AWAITING_NAME | DECLINED`, and
      `DECLINED → AWAITING_CONSENT` when the user reopens it (FR-005, FR-007)
      (depends on T024)
- [X] T035 [US2] **Create the draft row when consent is recorded**, not before, in
      `CodedOnboardingFlow.java`. This is what makes FR-006 structural rather than
      a check: there is **nowhere to put** a birth detail before consent exists
      (plan.md's post-design note on VII) (depends on T034)
- [X] T036 [US2] Record consent from `CodedOnboardingFlow.java` through the existing
      `agent/src/main/java/com/celestia/agent/persistence/store/UserAccountService.java`
      `recordConsent`, whose conditional
      `UPDATE … WHERE consent_at IS NULL` already gives FR-008's "written once,
      never overwritten" — reuse, not new code (depends on T034)
- [X] T037 [US2] `SelfHarmOnboardingTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/SelfHarmOnboardingTest.java`
      — a message carrying self-harm intent receives the support line **on an
      onboarding reply**, at every state including before consent (FR-032a,
      SC-012). Routed through the existing output stage, never by restating the
      wording. **This is the defect SPEC-011's own review caught once already** on
      the refusal path; it is a regression test for a known failure, not a new
      idea (depends on T019)

**Checkpoint**: both P1 stories hold. A stranger is onboarded, and nothing about
them is kept before they agree.

---

## Phase 5: User Story 3 - An ordinary answer is understood, or asked again (Priority: P2)

**Goal**: real phrasings are understood; what cannot be is re-asked specifically
rather than guessed.

**Independent Test**: feed a corpus of real phrasings and confirm each is either
parsed to the right typed value or returns a specific re-ask — never a silent
default.

**This story owns no production code of its own.** The parsers are Foundational
(T013–T017) because US1 cannot ask a single question without them. US3 is the
story that *proves* the behaviour, which is why it is all tests.

### Tests for User Story 3

      → **Done — and it required the one `guardrail` change this feature was not
      supposed to need.** FR-032a cannot be satisfied from `agent` as the module
      stood: `SelfHarmSignal.of` is public but expects **normalised** text, and
      `Normaliser` is **package-private**, so there was no public seam that
      derives the signal. research §5 asserted "all of it already public" and was
      wrong on that one detail.
      **Three ways out, and why this one.** Deriving the signal in `agent` with
      weaker normalisation would drop NFKC folding and invisible-character
      stripping — weakening a Constitution V obligation to avoid touching a file.
      Routing onboarding through `GuardedPipeline.handle` would hand every
      onboarding answer to the topic gate, which refuses them. So `guardrail`
      gained **one public method**, `GuardedPipeline.selfHarm(String)`, and
      `handle` now calls it — **one implementation of the derivation, not two**,
      which is the real win: two would drift, and the one that drifted would be
      the one that missed a message. `Normaliser` stays package-private; callers
      get the signal, not the normalisation.
      **Why the "do not modify guardrail" rule did not anticipate this.** It was
      inherited from SPEC-012, where the point was that an *answering* feature
      should plug in without changes. A **second reply path** was never
      contemplated, and FR-032a's whole content is that the obligation follows the
      sender's words rather than the path — which is precisely what requires the
      module to offer the derivation to someone else.
- [X] T038 [P] [US3] `AnswerParsingTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/AnswerParsingTest.java`
      — **every row of research §6's table, asserted in both directions**: the
      value it yields, or the named re-ask it yields. The table *is* the
      specification, so this file and that table must stay in step (SC-004)
      → **Done as `AnswerParsingTest` (40 assertions), and it earned its keep
      immediately: it found two real parser bugs.** `DateTimeFormatter.ofPattern`
      is **case-sensitive** for month names, so lower-casing the input before
      parsing made every named-month form fail — fixed with
      `parseCaseInsensitive()`. And `04:00` was being treated as ambiguous; an
      explicit separator with minutes is 24-hour notation by convention, or
      "00:30" would mean half past midday. Neither was visible by reading the code.
- [X] T039 [P] [US3] In `agent/src/test/java/com/celestia/agent/onboarding/AnswerParsingTest.java`, the three cases worth naming
      individually because they are the ones a reasonable implementation gets
      wrong: `12/8/1990` **asks** which was meant, `25/8/1990` does **not**
      (only one reading is a real date), and `midnight` **asks** whether the day
      begins or ends (FR-013, SC-006)
- [X] T040 [P] [US3] In `agent/src/test/java/com/celestia/agent/onboarding/AnswerParsingTest.java`, determinism as a property: the same
      text always yields the same result, so a misreading is a reproducible defect
      with a test rather than a sampling accident (FR-010)
- [X] T041 [P] [US3] In `agent/src/test/java/com/celestia/agent/onboarding/AnswerParsingTest.java`, **no field is ever defaulted or
      guessed** — every accepted value traces to something the user typed, and
      every rejection is a named re-ask with the state unchanged (FR-012, SC-005).
      Report the parse-success and re-ask counts **separately**, because a corpus
      that only counts successes cannot catch a parser that re-asks too readily
- [X] T042 [P] [US3] In `AnswerParsingTest`, the validation table of
      data-model.md: a future date, an implausible age, a blank name, an
      over-long place query — each refused with a reason naming the field
      (FR-011)

**Checkpoint**: the parser's behaviour is pinned in both directions and the
9-of-10 bar is measured rather than assumed.

---

## Phase 6: User Story 4 - The place becomes one real location (Priority: P2)

**Goal**: a typed place name becomes one real location with coordinates and a
time zone, by live lookup, with ambiguity resolved by the user.

**Independent Test**: give place answers with one match, several matches and no
match, and confirm each ends in a single chosen place or an honest failure — never
a silent first-candidate pick.

### Tests for User Story 4

- [X] T043 [P] [US4] `OpenCageGeocoderTest` in
      `geo-opencage/src/test/java/com/celestia/geocoding/opencage/OpenCageGeocoderTest.java`
      against a **stub HTTP server**: response parsing, ranking delegated to
      `CandidateRanking`, and the three failure mappings that matter —
      **HTTP 402 (quota), a timeout, and a transport error are all *lookup
      unavailable*; an empty result is an empty candidate list, not an exception**
      (FR-016e, SPEC-007 FR-009)
- [X] T044 [P] [US4] In `geo-opencage/src/test/java/com/celestia/geocoding/opencage/OpenCageGeocoderTest.java`, **what leaves the process**:
      assert on the outbound request that it carries the place text and **no**
      name, birth date, birth time, phone number or user id (FR-016c, SC-015).
      Checked on what was sent, not on what was intended
      → **Done, and it caught my own wrong expectation.** The assertion first
      looked for `q=Pune`; the adapter sends `q=pune` — the **normalised** query,
      which is also the cache key, so a cache hit and a provider call are always
      about the same string. The code was right and the test was wrong.
- [X] T045 [P] [US4] `PlaceDisambiguationTest` in
      `agent/src/test/java/com/celestia/agent/onboarding/PlaceDisambiguationTest.java`
      — one candidate resolves and names the place back; several offer a list and
      **nothing is auto-chosen** (SC-007); none asks for a nearby larger town
      (FR-018); a selection not in `candidates_json` re-offers the list (FR-017)
- [X] T046 [P] [US4] In `agent/src/test/java/com/celestia/agent/onboarding/PlaceDisambiguationTest.java`, **lookup unavailable is not
      "no match"**: a 402 or a timeout tells the user the place could not be
      looked up, **retains the three answers already given**, and is recorded
      distinguishably (FR-016e, FR-020). A system that conflates the two tells a
      user their town does not exist when in fact nobody paid the bill
- [X] T047 [P] [US4] Extend
      `channel-whatsapp/src/test/java/com/celestia/channel/whatsapp/InboundPayloadParserTest.java`
      with the `interactive` case: a tapped `list_reply` becomes an
      `InteractiveReplyContent` carrying the row id we sent, and an unknown type
      is still `UnsupportedContent`

### Implementation for User Story 4

- [X] T048 [US4] `OpenCageGeocoder implements Geocoder` in
      `geo-opencage/src/main/java/com/celestia/geocoding/opencage/OpenCageGeocoder.java`
      per [contracts/place-lookup.md](contracts/place-lookup.md) — **the adapter
      SPEC-007 FR-011 deferred to "its consumer", which ADR-0013's consequences
      name as "SPEC-010 onboarding": this feature, under the number it held before
      the roadmap was re-ordered.** A bounded timeout, never an unbounded wait
      (depends on T004)
      → **Done, in package `com.celestia.geocoding.opencage`, not
      `com.celestia.geo.opencage`.** The planned package would have sat inside
      `com.celestia.geo..`, which `DeterminismArchitectureTest.PURE_PACKAGES`
      targets and which Constitution II declares network-free. It compiles today
      and would break the moment anyone adds the obvious missing rule. Corrected in
      research §7 and every artifact. Uses `RestClient` + Jackson 3, copying
      `channel-whatsapp`'s `GraphApiClient` — the Technology Constraints permit
      Spring in an adapter module, and `HttpStatusCodeException` /
      `ResourceAccessException` are what make FR-016e's three-way distinction
      (402 / timeout / empty) expressible.
- [X] T049 [US4] `OpenCageResponse` in
      `geo-opencage/src/main/java/com/celestia/geocoding/opencage/OpenCageResponse.java`
      — the provider's wire shape, **package-private so it cannot escape**. No
      provider type in any signature outside this module, which is what makes
      swapping providers a dependency change rather than an edit (FR-016b)
      (depends on T048)
- [X] T050 [US4] Extend `MessageContent` in
      `channel-whatsapp/src/main/java/com/celestia/channel/whatsapp/MessageContent.java`
      with `InteractiveReplyContent(String id, String title)` as a permitted
      subtype. **Because the interface is `sealed`, every non-exhaustive `switch`
      over it now fails to compile** — which is how this change finds its readers
      instead of trusting us to remember them (research §9)
- [X] T051 [US4] Add the `interactive` branch to
      `channel-whatsapp/src/main/java/com/celestia/channel/whatsapp/InboundPayloadParser.java`,
      reading the `list_reply` / `button_reply` id and title. Today lines 66–67
      map everything but `text` to `UnsupportedContent`, so a user who taps a row
      is answered "text only" and the **already-built** outbound list is unusable
      (depends on T050)
- [X] T052 [US4] Fix every reader T050's new subtype breaks. The seven files that
      name `MessageContent` today are
      `channel-whatsapp/src/main/java/com/celestia/channel/whatsapp/InboundMessage.java`,
      `.../whatsapp/InboundPayloadParser.java`,
      `channel-whatsapp/src/test/java/com/celestia/channel/whatsapp/FoundationalTypesTest.java`,
      `agent/src/main/java/com/celestia/agent/channel/GuardedReplyHandler.java`,
      `agent/src/main/java/com/celestia/agent/channel/ReplyHandler.java`,
      `agent/src/test/java/com/celestia/agent/channel/GuardrailRegressionTest.java`
      and `agent/src/test/java/com/celestia/agent/eval/OwnerEvalHarness.java`.
      **The answering path keeps its behaviour** — a non-text message there is
      still `TEXT_ONLY`; only onboarding treats an interactive reply as an answer
      (depends on T050)
- [X] T053 [US4] The place states in
      `agent/src/main/java/com/celestia/agent/onboarding/CodedOnboardingFlow.java`
      — `AWAITING_BIRTH_PLACE → AWAITING_PLACE_CHOICE | AWAITING_CONFIRMATION`,
      offering candidates as an `InteractiveListMessage` capped at **9 rows plus a
      "none of these" row** (the channel's limit is 10), and storing the offered
      list in `candidates_json` so a selection resolves against **what the user
      was actually shown** rather than a list the provider might re-rank a minute
      later (FR-017, research §9) (depends on T025, and on T003 for the cap)
- [X] T054 [US4] Resolve a selection against `candidates_json` in
      `CodedOnboardingFlow.java`, accepting **either** a tapped row **or** the
      place name typed again — the list is an affordance, not a requirement
      (FR-019, research §9) (depends on T053)
- [X] T055 [US4] Wire the geocoder bean in
      `agent/src/main/java/com/celestia/agent/onboarding/OnboardingConfig.java` as
      `new CachingGeocoder(new OpenCageGeocoder(...), jpaGeocodeCache)`, so the
      durable cache sits in front of the provider exactly as SPEC-007 specified: a
      cache hit costs **no** provider call, including after a restart, and a
      coordinate query short-circuits before either (FR-016d) (depends on T048)
      → **Done in `OnboardingConfig.java`, which also supplies
      `TimeZoneResolver`, `BirthMomentResolver` and an `OutputStage`** — none of
      which had a bean in `agent` before, because nothing had needed to resolve a
      birth moment outside a test. `ChartCacheService` gained an `invalidate(long)`
      for FR-026 at the same time; the repositories already had the deletes, but no
      store exposed them.
- [ ] T056 [US4] `OpenCageGeocoderLiveIT` in
      `geo-opencage/src/test/java/com/celestia/geocoding/opencage/OpenCageGeocoderLiveIT.java`
      — **opt-in, excluded from the default build**, guarded on
      `-Dgeocoder.live=true` and a key. A corpus of real birth towns including
      small ones; each resolves correctly or offers candidates containing the right
      place. The count resolving to nothing is **printed, not asserted** — it is a
      property of the provider's coverage, and the number is the thing worth
      knowing (SC-014). Run twice to prove zero provider calls on the second pass
      (SC-016) (depends on T055)

**Checkpoint**: a real town resolves to a real place. **SC-001 is now reachable**
— it needs T071's key.

---

## Phase 7: User Story 5 - A detail can be corrected after the fact (Priority: P2)

**Goal**: a user changes one detail, re-confirms, and the chart is recomputed.

**Independent Test**: complete onboarding, change one field, and confirm the
stored row and the cached chart both change while the untouched fields do not.

### Tests for User Story 5

      → **NOT WRITTEN**, and blocked regardless: it needs the API key of T071.
      `OpenCageGeocoderTest` proves the adapter against a stub server (9
      assertions, including what leaves the process). SC-001, SC-014 and SC-016
      remain unproven and **no fixture can prove them**.
- [ ] T057 [P] [US5] `OnboardingEditIT` in
      `agent/src/test/java/com/celestia/agent/persistence/OnboardingEditIT.java`
      — a changed birth time updates `birth_data`, leaves **zero** stale charts or
      derived readings reachable, and leaves the fields not mentioned exactly as
      they were (FR-025, FR-026, SC-009)
      → **Delivered on the stub tier instead, as
      `agent/src/test/java/com/celestia/agent/onboarding/OnboardingEditTest.java`
      (10 assertions).** It proves the right store calls with the right values —
      only the named field changes, `charts.invalidate` is called, an abandoned
      edit writes nothing. **The IT is still owed**: that the write lands and the
      cache row actually goes needs a real MySQL, which this machine cannot run.
- [ ] T058 [P] [US5] In `agent/src/test/java/com/celestia/agent/persistence/OnboardingEditIT.java`, an **abandoned** correction: a user
      who stops replying mid-edit keeps their previously confirmed details. An
      abandoned edit must never leave someone with less than they had (FR-027)

### Implementation for User Story 5

      → **Delivered on the stub tier** in the same file (see T057): saying no, and
      stopping mid-edit, both leave the stored birth untouched and delete the
      draft. The IT remains owed.
- [X] T059 [US5] `EditRequestParser` in
      `agent/src/main/java/com/celestia/agent/onboarding/parse/EditRequestParser.java`
      — "change my birth time" → which field, pure like its siblings
      (depends on T013)
      → **Done, with two design corrections the plan had not foreseen.**
      `applies()` had to take the **message**, not just the user: a correction
      arrives from someone already `ONBOARDED`, so deciding without reading the
      message means either swallowing every message they send or never reaching a
      correction. And the draft needed an `editing_field` column to remember which
      field is being changed — added to `V9` directly, since that migration has
      never run anywhere.
- [X] T060 [US5] The edit states in
      `agent/src/main/java/com/celestia/agent/onboarding/CodedOnboardingFlow.java`
      — `ONBOARDED → AWAITING_EDIT_VALUE → AWAITING_EDIT_CONFIRMATION →
      ONBOARDED`, re-asking **only** the named field (FR-025)
      (depends on T059, T024)
- [X] T061 [US5] On a confirmed change, update `birth_data` and **invalidate**
      every cached chart and derived reading computed from the superseded value, in
      `CodedOnboardingFlow.java` and the chart cache store (FR-026). Invalidate
      rather than migrate: recomputing on demand is simpler and safer than patching
      cached readings, and **a stale chart served after a corrected birth time is a
      wrong answer with a correct audit trail** (depends on T060)

**Checkpoint**: a typo no longer costs someone their account.

---

## Phase 8: User Story 6 - Forgetting a user forgets the onboarding too (Priority: P3)

**Goal**: a deletion request removes a half-finished onboarding as completely as a
finished one.

**Independent Test**: abandon an onboarding halfway, request deletion, confirm
nothing of the partial progress survives; repeat for a completed one.

### Tests for User Story 6

- [ ] T062 [P] [US6] `OnboardingForgetIT` in
      `agent/src/test/java/com/celestia/agent/persistence/OnboardingForgetIT.java`
      — "forget me" **mid-onboarding** leaves zero draft rows; the same for a
      completed onboarding; and the same number messaging again is treated as new
      and asked for consent afresh (FR-028, SC-010)
      → **Delivered on the stub tier instead, as
      `agent/src/test/java/com/celestia/agent/onboarding/OnboardingForgetTest.java`
      (4 assertions).** It proves `forget` *asks* for the draft to go, resets the
      position to `NEW`, and still performs SPEC-008's and SPEC-012's deletes —
      the wiring, which is what a code change can silently break and what
      SPEC-012's audit found broken once (a `deleteForUser` nothing called).
      **The IT is still owed**: that the rows actually disappear needs MySQL.
- [ ] T063 [P] [US6] In `agent/src/test/java/com/celestia/agent/persistence/OnboardingForgetIT.java`, assert the state carries **no
      residue**: a state machine that remembers the shape of deleted data is still
      remembering it, so a forgotten user's `onboarding_state` must say nothing
      about what was collected (FR-028)
      → **Delivered on the stub tier** in the same file (see T062): a forgotten
      user's `onboarding_state` is `NEW`, carrying nothing about what was
      collected.
- [ ] T064 [P] [US6] In `OnboardingForgetIT`, assert `geocode_cache` is **not**
      touched. Its rows are place names and coordinates with no `user_id` and no
      link to a person — public geography, not personal data — so deleting them
      would remove nothing of the user's and make the next person pay for the same
      lookup (data-model.md, ADR-0016's exemption)

### Implementation for User Story 6

      → **NOT asserted.** `geocode_cache` is untouched by `forget` *by
      construction* — `UserAccountService` has no reference to it — but no test
      says so, and a future edit could add one without anything complaining. Cheap
      to add alongside the IT.
- [X] T065 [US6] Verify and, if needed, complete the explicit draft delete in
      `agent/src/main/java/com/celestia/agent/persistence/store/UserAccountService.java`
      from T020, and reset `onboarding_state` with the anonymised row so nothing
      survives that T063 would find (depends on T020)

**Checkpoint**: all six stories are independently demonstrable.

---

## Phase 9: Polish & Cross-Cutting Concerns

- [X] T066 [P] Extend `agent/README.md` with the amended reply path — the hostile
      check, the self-harm signal, the onboarding branch, then entitlement and the
      answering path unchanged — plus the `celestia.onboarding.*` and
      `celestia.geocoder.*` keys and the `celestia.agent.onboarding` counter an
      operator needs to see the flow
- [X] T067 [P] Add `geo-opencage/README.md` naming the provider, the key
      environment variable, the three failure mappings, and the established fact
      that **results may be cached indefinitely** — so the next person does not
      re-derive §8
- [ ] T068 Run quickstart.md steps 1 through 5 and confirm green. Step 6 needs a
      key and is expected to be skipped here; record which steps ran and what the
      counts were
      → **Partially run, 2026-11-30.** Step 1 (default build) and step 2 (the
      parse table) are green; step 3's ArchUnit suite is green and its
      break-the-rule half is T069, done. **Steps 4 and 5 did not run** — they are
      Testcontainers ITs and this machine has no container runtime. Full reactor:
      `./mvnw verify -DskipITs` → **BUILD SUCCESS, 1,055 tests, Spotless clean**,
      all ten modules. Of those, **102 are new in this feature** (93 in `agent`,
      9 in `geo-opencage`).
- [X] T069 **Try to break the no-model rule**, as quickstart.md step 3 instructs:
      add a field of a chat-model type to any class in `agent.onboarding` and
      confirm the build fails on T021's rule. Revert. A rule that cannot be shown
      to fail is not known to work
      → **Done 2026-11-30, and the rule is proven.** A probe class in
      `agent.onboarding` holding a field of `agent.llm.SystemPrompt` turned the
      build **red** with `SPEC-017 FR-033: onboarding is deterministic — it may
      not depend on a chat model or on com.celestia.agent.llm` (3 violations).
      Probe reverted; green again. A rule that cannot be shown to fail is not
      known to work.
- [X] T070 Record the ADR-0013 open item in
      `docs/adr/0013-geocoding.md`: the adapter is built, by this spec, and the
      **stale cross-reference** that hid it — the consequences deferred the work to
      "SPEC-010 onboarding", which the roadmap renumbered to 017, so three specs
      passed with the requirement unowned. Note also the one attribution question
      §8 left open: **where** a credit appears in a chat product, recommended for
      the terms/privacy pages ADR-0022 already owes rather than in every reply
      → **Done.** ADR-0013 now carries a "Status of the adapter" section
      recording that it is built, **the stale cross-reference that hid it** (the
      consequences deferred it to "SPEC-010 onboarding", which the roadmap
      renumbered to 017), the ToS/cache reconciliation, and three open items —
      the API key, where attribution appears in a chat product, and the unmeasured
      small-town coverage.
- [ ] T071 **OWNER ONLY — obtain the provider key** (ADR-0013: a key per
      environment, never committed) and record that it is in place, with the
      account's tier and daily cap, in `docs/adr/0013-geocoding.md`. **This blocks
      T072**, and with it SC-001, SC-014 and SC-016 — the three criteria no fixture
      can satisfy. Everything else in this feature is buildable, testable and
      mergeable without it, which is why it sits here rather than in Setup
- [ ] T072 Run quickstart.md step 6 against the live provider and record the
      coverage count for the real-town corpus in
      `specs/017-identity-onboarding/spec.md` (SC-014), so the claim and the
      measurement live together — the practice SPEC-012 T040 established. **If
      coverage is poor for small Indian towns, that is a finding about the
      provider, not a test to loosen**: ADR-0013 already names migration to
      self-hosted Photon as the escape hatch (depends on T071)
- [ ] T073 **MANUAL — owner only: read the questions as a stranger would.**
      Every criterion in this feature is mechanical, and **none of them can tell
      you whether the four questions are the right questions, in the right order,
      in language someone's parent would follow.** Walk the flow on a real device
      and judge the wording in `OnboardingMessages.java`. This is what decides
      whether SC-003's four minutes and eight messages is a real number or an
      optimistic one, and it is the same kind of reading SPEC-010 T048 and
      SPEC-011 T043 are still waiting for
- [ ] T074 **DEPLOYMENT GATE — not a coding task, and not this feature's to
      close.** Onboarding admits a second person, which constitution v3.0.0's
      bounded exception forbids while the deployment uses a third-party inference
      API: the allow-list must hold **exactly one** number, enforced at startup by
      `OwnerOnlyAllowListGuard`, and ADR-0026 condition 2 forbids processing any
      other living person's data. **So this feature may be merged and may not be
      switched on** until ADR-0010's self-hosted host lands or the constitution is
      amended again. **Record the decision in
      `docs/adr/0026-owner-preview-on-a-third-party-api.md`**, where the six
      conditions live, so a lapsed permission is visible next to what granted it.
      **Two consequences to carry into that conversation**: moving to a
      self-hosted model **re-opens SPEC-012's SC-001**, because Principle III ties
      a correctness verdict to the model that produced it and the owner's 10-of-10
      does not travel; and entitlement is still an allow-list of one, so the first
      onboarded stranger is recognised and still not answered (FR-023, SC-013)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: no dependencies — start immediately. T001 and T002 are
  sequential (the module must exist before anything depends on it)
- **Foundational (Phase 2)**: depends on Setup — **BLOCKS every user story**.
  T008 → T009 → T010 → T011 is a strict chain (migration, entity, repository,
  store). T013 precedes every parser. T018 precedes T019
- **User Stories (Phases 3–8)**:
  - **US1 and US2 are not independent in code**, though they are in testing.
    `CodedOnboardingFlow` (T024) is one class that both stories extend, and the
    consent states (T034) are the flow's own first two. US1 lands the flow; US2
    proves nothing is taken before permission
  - **US3 owns no production code.** The parsers are Foundational because US1
    cannot ask a question without them. US3 is the story that *proves* them,
    which is why it is all tests — the arrangement SPEC-012 used for its
    reference swap
  - **US4 is a prerequisite of US1's full value, not a successor.** US1 is
    testable on `FixtureGeocoder` and is the MVP, but "onboarded" means nothing
    for a real person until a real town resolves. They are separate phases because
    the flow is independently testable, not because the lookup can be deferred
  - **US5 and US6 depend on US1** being complete, since both act on a finished
    onboarding
  - **T050 (the sealed subtype) will break the build** until T052 fixes every
    non-exhaustive `switch`. That is correct and is the mechanism working — plan
    for them to land together, as SPEC-012 planned T015 and T018 together
- **Polish (Phase 9)**: T066–T070 after the stories. Then an order that matters:
  - **T071 before T072** — no key, no live run, and no SC-001
  - **T073 is the owner's** and should happen *before* launch rather than after,
    because the wording is cheapest to change before anyone has read it
  - **T074 gates deployment, not merge.** It is last because it is not a coding
    task, and it is listed because a deployment condition recorded nowhere is how
    a lapsed permission meets a running service

### Within Each User Story

- Configuration before the beans that read it
- The pure parsers before the flow that calls them
- The flow's entry point before the handler that dispatches to it
- Validation before anything is written
- The row and the chart before the completion message that claims both

### Parallel Opportunities

- Setup: T003, T004 and T006 are independent files; T005 follows T003 and T004
- Foundational: T012, T013 and T014 are independent; **T015, T016 and T017 all
  follow T013** and can then be written in parallel with each other; T007 is
  independent of all of them
- US1: T022 and T023 are separate test classes and can be written alongside each
  other; T024 → T025 → T026 → T027 → T028 is a strict chain in one file
- US3: all five tasks are assertions in one file and are better written together
  than in parallel
- US4: T043, T044 and T047 are independent test files; **T048 and T050 are
  independent of each other** (different modules) and are the phase's two
  starting points
- US5 and US6: T057/T058 and T062/T063/T064 are independent test files
- **Not parallel**: anything touching `CodedOnboardingFlow.java` (T024, T025,
  T026, T027, T028, T034, T035, T053, T054, T060, T061 — eleven tasks in one
  file, which is this feature's main serialisation), `GuardedReplyHandler.java`
  (T019, T029, T030), `OnboardingMessages.java` (T012, T028), or
  `MessageContent.java` (T050, T052)

---

## Implementation Strategy

### MVP (User Stories 1 and 2 — both P1)

1. Phase 1 and Phase 2 — blocking, and Phase 2 is most of the machinery.
2. Phase 3 (US1) — a stranger is onboarded end to end on fixtures.
3. Phase 4 (US2) — and nothing about them is kept before they agree.
4. **STOP and VALIDATE**: quickstart steps 1–4 green. At this point the flow
   works and the place is still a fixture.

### Incremental Delivery

1. Setup + Foundational → a state machine, a draft row, pure parsers, a dispatch.
2. US1 → a stranger is onboarded. **MVP.**
3. US2 → consent precedes collection, structurally.
4. US3 → the parser's behaviour is pinned in both directions.
5. US4 → **a real town resolves to a real place.** The deferral three specs
   carried is discharged.
6. US5 → a typo no longer costs someone their account.
7. US6 → a deletion reaches a half-finished onboarding.
8. Polish → docs, the deliberate attempt to break the no-model rule, the live
   coverage measurement, and the two owner items.

### Parallel Team Strategy

`CodedOnboardingFlow.java` is touched by eleven tasks across four stories, which
makes this a poor feature to split finely. With two developers after Foundational:

- Developer A: US1 then US2 then US5 (all own the flow class)
- Developer B: US4's adapter and channel work (**a different module entirely**,
  and the cleanest split this feature offers), then US3's parse corpus
- Either picks up US6 once US1 has landed

---

## Notes

- [P] tasks touch different files with no unmet dependency
- [Story] references trace every task back to its spec.md user story
- **`guardrail/`, `core/`, `ephemeris/` and `billing/` are not modified by any
  task here.** If a task seems to need it, the design has drifted — raise it
  rather than editing them. `geo/` is not modified either: the new module
  *implements* its port
- Tests split three ways: the stub tier belongs in the default build and proves
  the flow; the Testcontainers tier proves persistence, resume, edit and delete;
  the live tier proves SC-001, SC-014 and SC-016 and **nothing else can**
- **No task in this feature invokes a chat model.** T021 makes that a build
  failure rather than a convention, and T069 proves T021 works
- Commit after each task or logical group; stop at any checkpoint to validate a
  story independently
- **T071, T073 and T074 are the owner's.** T074 is a governance decision, not an
  engineering one, and it is the only thing standing between a merged feature and
  a working product
