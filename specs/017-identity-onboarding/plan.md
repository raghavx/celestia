# Implementation Plan: Identity & Onboarding

**Branch**: `017-identity-onboarding` | **Date**: 2026-11-30 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/017-identity-onboarding/spec.md`

## Summary

Four questions, a coded state machine, one new table, and the place lookup that
three specs deferred.

- **No model, anywhere on this path.** FR-033 decided it, and the consequences are
  all simplifications: no constitution amendment, no ArchUnit change, no topic
  gate involvement, and SC-011 becomes a dependency rule instead of a runtime
  count. Parsing is a table of accepted shapes (research §6) whose ambiguous cases
  are *asked about* rather than resolved by convention.
- **A plain enum and a transition function.** Twelve states, one linear path with
  two loops. Every unparseable answer is a self-loop, so "the state does not
  advance" is the default rather than something each branch remembers.
- **A draft table, because `birth_data` cannot hold a draft.** Its `place_name`,
  `lat`, `lon`, `zone_id` and `birth_utc` are all `NOT NULL`; making them nullable
  to store a half-finished person would weaken the one table every chart is
  computed from. `onboarding_draft` keeps `birth_data` meaning *confirmed,
  complete, chartable*.
- **One new step before entitlement, and that is the only reordering.** SPEC-012
  FR-001 put entitlement before everything; left alone, every stranger gets the
  not-open message instead of a first question. FR-034 amends it to *before
  anything that answers*. The answering path's order is untouched from step 2 on.
- **`geo-opencage`, a new module.** `geo` is pure by Constitution II and SPEC-007
  FR-011 already said the HTTP binding lives outside it. `payments-razorpay` →
  `billing` is the precedent, exactly.
- **The provider's terms were read, and the cache we already built is fine.**
  FR-016f existed because ADR-0013 named "ToS and caching constraints" then made
  the cache required and never reconciled the two. It took one page: results may
  be stored indefinitely, so `geocode_cache` needs no expiry.

## Technical Context

**Language/Version**: Java 25 (ADR-0007). No new language or build tooling.

**Primary Dependencies**: **none new for the flow** — `java.time` and the existing
Spring Boot 4.1.x stack carry it. One new *module*, `geo-opencage`, using the HTTP
client already on the classpath; no provider SDK, because the provider's API is
one GET returning JSON and an SDK would put a provider type where Constitution IX
forbids one.

**Storage**: MySQL via the existing stores. **One new table**,
`onboarding_draft` (Flyway `V9__`), reached through an entity/repository/store trio
in the layering SPEC-008 established and `PersistenceArchitectureTest` guards. It
holds four personal-data columns, so it joins the "forget me" delete explicitly
rather than relying on its foreign key's cascade. `app_user.onboarding_state` and
`consent_at` already exist and are finally read. `geocode_cache` and
`JpaGeocodeCache` already exist and are populated, unchanged.

**Testing**: JUnit 5 + AssertJ + Mockito. **Three tiers, and knowing which proves
what is the point:**

1. **Default build, `FixtureGeocoder` + a stub HTTP server** — the parse table,
   the state machine, the disambiguation, every failure branch, the self-harm
   line, and the ArchUnit rules. **This is where correctness lives**, and it needs
   no key and no container.
2. **Testcontainers + a real MySQL, `verify`** — the flow end to end, resume
   across a restart, the correction, the "forget me" (SC-008, SC-009, SC-010).
   Needs Docker (ADR-0008).
3. **A live provider key, opt-in** — SC-001, SC-014 and SC-016, and **nothing
   else can prove them**. Excluded from the default build so a clone with no key
   still builds green, exactly as SPEC-012's eval harness is.

**Target Platform**: JVM. **No model environment at all** — the first feature
since SPEC-011 for which that table is empty, and the reason FR-033 was worth
taking.

**Project Type**: Spring Boot application code in the existing `agent` module,
plus one new adapter module.

**Performance Goals**: a reply per step in well under a second, since no step does
more than one short parse, one or two row writes and at most one bounded HTTP call
that a cache hit skips. The user-facing budget is SC-003's **under 4 minutes and
no more than 8 messages**, which is dominated by human typing speed rather than by
anything here — which is why the honest risk to it is the *wording* of the
questions, not their latency.

**Constraints**:
- Constitution II: `ephemeris`, `core`, `geo`, `billing` and `guardrail` stay
  pure. The flow is in `agent`; the HTTP adapter is in its own module.
- Constitution V (NON-NEGOTIABLE): no code path reaches a chat model except
  through the guardrail — satisfied here by **there being no such path**.
- Constitution VI: a coded FSM with explicit validation and a confirmation step,
  with state in the database and never in a model's memory.
- Constitution VII: consent before collection; the draft joins the hard delete;
  only the place text leaves the system (FR-016c).
- ADR-0013: the provider is chosen; the key is per-environment and never
  committed.
- **The deployment condition**, which is not a code constraint and is the reason
  this feature cannot be switched on: see *What stops this shipping* below.

**Scale/Scope**: one user at a time, no concurrency bound needed because no permit
is taken. Twelve states; four collected fields; one new table; one new module with
one class implementing one existing interface; two additive changes to
`channel-whatsapp`; one new ArchUnit rule; three modified classes in `agent`.
Roughly **13 new test classes** across the three tiers, of which one needs
Docker and two need a key.

## Constitution Check

*GATE: checked before Phase 0, re-checked after Phase 1. Run against **v3.0.0**.*

| Principle | How this plan complies | Status |
|-----------|------------------------|--------|
| I Spec-driven | spec → 2 clarifications answered → this plan → tasks. ADR-0013 was already accepted; the one decision this feature needed (FR-033) is recorded in the spec's Clarifications with its rejected option priced | ✅ |
| II Deterministic core | Nothing is added to `ephemeris`, `core`, `geo`, `billing` or `guardrail`. The parsers are pure and take a reference date as a **parameter** rather than reading a clock, but live in `agent` because a package rule proves what a module would, for none of the build cost (research §1). `geo-opencage` is an adapter, not a pure module, and is absent from II's list by design | ✅ |
| III Correctness gated | Golden charts untouched. **The new correctness surface is the parse table**, and it is gated the same way: research §6's table *is* the test suite, asserted in both directions. Worth stating plainly — a misread birth time produces a chart that no golden test can catch, because the chart is correct for the data it was given. That is why SC-005 forbids a defaulted field outright rather than bounding how often one is wrong | ✅ |
| IV LLM never calculates | Vacuously and permanently: no LLM is on this path (FR-033), and an ArchUnit rule makes reaching for one a red build rather than a review comment | ✅ |
| V Guarded single path (NON-NEGOTIABLE) | **The route to an answer is unchanged.** V's bullet — no code path reaches a chat model except through the guardrail — holds because onboarding reaches none. The hostile and oversize checks run **first, for every inbound message**, before any branch (FR-032), and a self-harm signal is honoured on an onboarding reply too (FR-032a). What moves is the *entitlement* step, and only relative to onboarding: see the note below | ✅ see note |
| VI Deterministic flows | This feature *is* VI. A coded FSM with explicit validation and a confirmation step; collected state in `onboarding_draft` and `app_user`, never in a model's memory. VI's structured-output clause is **unused rather than violated** — it limits a model's role in these flows without requiring one | ✅ |
| VII Data protection | Consent is captured on first contact and before any detail is requested or stored (FR-005, FR-006, SC-002); `consent_at` is written once by the existing conditional update; `onboarding_draft` joins the hard delete explicitly (FR-028, SC-010). **New exposure**: a place name reaches a third-party geocoder — bounded to the place text alone, with no name, date, time, phone or id (FR-016c, SC-015), and `geocode_cache` is exempt from deletion because its rows are public geography with no `user_id` | ⚠️ see note |
| VIII Payments | **Deliberately deviated, inherited from SPEC-012, and now visible to a user.** A person completes onboarding with no subscription. Recorded under Complexity Tracking | ⚠️ tracked |
| IX Adapters at the edge | `geo-opencage` is this principle applied: a provider adapter in its own module, no provider type in any signature outside it, swapping providers is a dependency change. `channel-whatsapp` gains one permitted subtype and one parser branch — additive, and `sealed` means every non-exhaustive reader fails to compile rather than silently missing the case | ✅ |
| X Toolkit is the judgement (NON-NEGOTIABLE) | Not touched. Onboarding produces no interpretation of any kind (FR-029), names nothing, and never reaches the toolkit | ✅ |

**Note on V.** The principle fixes one route *to an answer*, and that route is
byte-for-byte unchanged: entitlement → gate → model → output stage, steps 2
through 9 of `GuardedReplyHandler`. What FR-034 changes is that a message which is
**not** on its way to an answer no longer has to clear the entitlement check
first. SPEC-012 FR-001's "before anything else in the reply path" was written when
answering was the only thing a message could cause; it is amended in the spec to
*before anything that answers*, with three bounds making the new exposure
affordable — no turn permit (FR-035), no model, no chart before completion
(FR-036). Entitlement decides whether a question is answered, never whether a
person may be known. **This is a SPEC-012 amendment, not a constitution one**, and
it is recorded in the spec rather than inferred here.

**Note on VII.** Two exposures, and they are of very different sizes. The *place
name* now reaches a third-party geocoder; FR-016c reduces that to a string
detached from whose birth it describes, which is a far smaller disclosure than the
inference provider already receives under v3.0.0's exception. The larger exposure
is the one this feature does not create but does make reachable: **a person who
is not the owner typing their birth details into the product at all.** That is the
deployment condition below, and no amount of code changes it.

## What stops this shipping

Not a defect, and not a schedule. **Constitution v3.0.0's bounded exception
permits the current third-party inference provider only while the allow-list holds
exactly one number**, enforced at startup by `OwnerOnlyAllowListGuard`, with
ADR-0026 condition 2 forbidding the processing of any other living person's data.
Onboarding's entire purpose is to admit a second person.

So this feature is **buildable, testable and mergeable now, and not deployable**
until one of two things happens: ADR-0010's deferred self-hosted host lands, or
the constitution is amended again. SPEC-012's plan already said the permission
"lapses automatically when sign-up opens, and a lapsed permission with a running
service is a defect rather than a grace period" — this is that moment arriving.

**Two consequences worth naming now rather than at launch.** Moving to a
self-hosted model **re-opens SC-001 of SPEC-012**, because Principle III ties a
correctness verdict to the model that produced it; the owner's 10-of-10 verdict
does not travel. And entitlement is still an allow-list of one, so the first
onboarded stranger will be recognised and still not answered — which the spec
makes an explicit, honest reply (FR-023, SC-013) rather than a confusing silence.

## Project Structure

### Documentation (this feature)

```text
specs/017-identity-onboarding/
├── plan.md                  # this file
├── research.md              # Phase 0 — eleven questions, each resolved
├── data-model.md            # Phase 1 — the state machine, the draft table, the order
├── quickstart.md            # Phase 1 — six validation steps, and what none of them proves
├── contracts/
│   ├── onboarding-fsm.md    # what agent.onboarding exposes, and its ten guarantees
│   ├── place-lookup.md      # the adapter's obligations, and the provider facts
│   └── inbound-content.md   # receiving a tapped row, and why it is safe to add
├── checklists/requirements.md
└── spec.md
```

### Source Code (repository root)

```text
agent/src/main/java/com/celestia/agent/onboarding/
├── package-info.java              # no model here, and why (FR-033) — read before changing
├── OnboardingState.java           # the twelve states, a closed enum
├── OnboardingFlow.java            # the one entry point
├── CodedOnboardingFlow.java       # the transition function — Constitution VI's "coded"
├── OnboardingMessages.java        # every question and re-ask, as fixed product text
├── OnboardingProperties.java      # celestia.onboarding.*
├── OnboardingConfig.java
└── parse/
    ├── package-info.java          # pure: no Spring, no IO, no clock — a date arrives as a parameter
    ├── Parsed.java                # a validated value, or a named re-ask. Never an exception
    ├── BirthDateParser.java       # research §6's table, dates
    ├── BirthTimeParser.java       # research §6's table, times and "don't know"
    ├── ConsentParser.java
    ├── ConfirmationParser.java
    └── EditRequestParser.java     # "change my birth time" -> which field

agent/src/main/java/com/celestia/agent/persistence/
├── entity/OnboardingDraftEntity.java
├── repository/OnboardingDraftRepository.java
└── store/OnboardingDraftStore.java

agent/src/main/resources/
├── db/migration/V9__onboarding_draft.sql
└── application.yml                # edited: celestia.onboarding.*, celestia.geocoder.*

geo-opencage/                      # NEW MODULE — the adapter SPEC-007 FR-011 deferred
├── pom.xml                        # depends on geo, nothing else of ours
└── src/main/java/com/celestia/geocoding/opencage/
    ├── package-info.java
    ├── OpenCageGeocoder.java      # implements geo.place.Geocoder
    ├── OpenCageProperties.java    # base-url, api-key, timeout, max-candidates
    └── OpenCageResponse.java      # the wire shape — package-private, never escapes

MODIFIED:
├── pom.xml                                     # geo-opencage in <modules>
├── agent/pom.xml                               # depend on geo-opencage
├── agent/.../channel/GuardedReplyHandler.java  # steps 0, 0a and 1 (data-model.md)
├── agent/.../persistence/store/UserAccountService.java   # forget the draft (FR-028)
├── channel-whatsapp/.../MessageContent.java    # + InteractiveReplyContent
└── channel-whatsapp/.../InboundPayloadParser.java        # + the interactive branch

agent/src/test/java/com/celestia/agent/
├── onboarding/AnswerParsingTest.java            # research §6's table, both directions
├── onboarding/OnboardingFlowTest.java           # every transition and every self-loop
├── onboarding/ConsentBeforeCollectionTest.java  # FR-006, SC-002
├── onboarding/SelfHarmOnboardingTest.java       # FR-032a — the defect SPEC-011 caught once
├── onboarding/PlaceDisambiguationTest.java      # FR-017, SC-007 — never auto-chosen
├── onboarding/MultiFieldAnswerTest.java         # FR-015
├── architecture/DeterminismArchitectureTest.java  # MODIFIED: the no-model-in-onboarding rule
├── channel/GuardedReplyHandlerTest.java         # MODIFIED: the amended order
├── persistence/OnboardingFlowIT.java            # end to end, real MySQL
├── persistence/OnboardingEditIT.java            # SC-009, cache invalidation
└── persistence/OnboardingForgetIT.java          # SC-010, partial and complete

geo-opencage/src/test/java/com/celestia/geocoding/opencage/
├── OpenCageGeocoderTest.java                    # stub HTTP: parsing, 402, timeout, empty
└── OpenCageGeocoderLiveIT.java                  # OPT-IN, needs a key: SC-001, SC-014, SC-016

channel-whatsapp/src/test/.../InboundPayloadParserTest.java   # MODIFIED: the interactive case
```

**Structure Decision**: one new package in `agent` (`onboarding`, with a pure
`parse` sub-package), one new adapter module (`geo-opencage`), and additive
changes to two files in `channel-whatsapp`. Nothing in `core`, `geo`, `guardrail`,
`ephemeris` or `billing` changes.

`onboarding/parse` is a separate sub-package for the same reason SPEC-012 split
out `llm/tools`: it is where a specific constitutional risk concentrates. There,
it was what the model could reach; here, it is the code that turns a stranger's
typing into the numbers every future reading rests on. Keeping it pure and
together makes "what can misread a birth date?" a question you answer by listing a
directory.

## Phase 0 — Research

All eleven questions resolved in [research.md](research.md): where the code lives
and what may be pure (§1), the state machine as an enum rather than a framework
(§2), why the draft cannot live in `birth_data` (§3), where onboarding is
dispatched and how the topic gate stays out of it (§4), the self-harm obligation
on an onboarding reply (§5), the parse table and why ambiguity is asked about
rather than conventioned away (§6), the adapter as its own module (§7), **the
provider's terms checked against the cache we already built** (§8), receiving a
tapped row (§9), proving no model is involved (§10), and what an unentitled
stranger can make the system spend (§11).

Two of those changed the spec rather than merely informing the plan: §5 added
**FR-032a**, and §8 resolved **FR-016f** with a fact rather than an intention.

## Phase 1 — Design & Contracts

[data-model.md](data-model.md), [contracts/onboarding-fsm.md](contracts/onboarding-fsm.md),
[contracts/place-lookup.md](contracts/place-lookup.md),
[contracts/inbound-content.md](contracts/inbound-content.md),
[quickstart.md](quickstart.md).

### Post-design Constitution re-check

Re-checked against v3.0.0 after the design above. All gates hold, two with the
notes already given, and four points are worth stating explicitly:

- **V:** the design strengthens the single path rather than straining it. Before
  this feature, "no code path reaches the chat model except through the guardrail"
  was enforced by two rules naming two classes. After it, a **third** rule says the
  onboarding package may not even *depend* on the model packages — so the one
  place a future developer would plausibly reach for structured-output parsing
  fails at build time with the reason attached.
- **VI:** the transition table in `data-model.md` is the principle in one page.
  Two properties are structural rather than promised: every invalid answer is a
  self-loop, so state cannot advance on an unvalidated value; and resuming an
  abandoned flow is a column read, not a recovery procedure.
- **VII:** consent precedes collection by construction, not by ordering
  discipline — `onboarding_draft` is created *when consent is recorded*, so there
  is nowhere to put a birth detail before then. That is a stronger guarantee than
  a check, and it is why FR-006 is cheap to satisfy.
- **IX:** the `sealed` interface in `channel-whatsapp` is the useful detail.
  Adding a permitted subtype makes every non-exhaustive `switch` over
  `MessageContent` a compile error, so the change *finds* its readers instead of
  trusting us to remember them.

## Complexity Tracking

| Deviation | Why it is needed | Why the simpler, compliant path was rejected |
|-----------|------------------|----------------------------------------------|
| **A new Maven module**, `geo-opencage`, for one class implementing one interface | Constitution II makes `geo` pure — no network — and SPEC-007 FR-011 already required the HTTP binding to live outside it. Constitution IX puts adapters at the edge. The module is the smallest unit that makes "which provider?" answerable by reading a dependency rather than grepping an application module | Putting the adapter in `agent` would work and compile. Rejected because both existing provider adapters took the module route (`payments-razorpay` → `billing`, `channel-whatsapp`), and a third shape for the third adapter is drift that costs more to live with than a `pom.xml` costs to add |
| **Constitution VIII**: a person completes onboarding with no subscription and no quota check | Inherited from SPEC-012, whose `EntitlementService.check` is the seam SPEC-018 fills. The roadmap stages onboarding (017) before plans and payments (018–020) deliberately, so that identity can be built and judged before a billing surface exists | Building SPEC-018 first would gate onboarding on plan CRUD, subscription lifecycle and quota arithmetic. The deviation is bounded and, unlike in SPEC-012, now **visible to a user** — which the spec answers with an honest reply rather than a silence (FR-023, SC-013). **This remains the reason this feature must not quietly become the public launch**, alongside the deployment condition above |
| **Two files changed in a module this feature does not own** (`channel-whatsapp`, SPEC-009) | FR-019 cannot hold without receiving a tapped row, and the outbound half of the interactive list is already built and currently useless. **ADR-0013 assigns this disambiguation UX to onboarding** explicitly | Leaving it out and using numbered text replies only was considered and is kept as the *fallback* (research §9). Rejected as the primary mechanism because ADR-0013 chose the list and the sending code exists; building a second affordance to avoid a two-line parser change is the more complex option, not the simpler one |

| **One public method added to `guardrail`** (`GuardedPipeline.selfHarm(String)`), which tasks.md said no task should need | FR-032a requires the self-harm support line on an onboarding reply, and no public seam derived the signal: `SelfHarmSignal.of` expects *normalised* text and `Normaliser` is package-private. Discovered during implementation; research §5 had asserted the mechanism was already public and was wrong | The two alternatives were worse. Re-deriving the signal in `agent` would have used weaker normalisation — no NFKC folding, no invisible-character stripping — **weakening a Constitution V obligation to avoid touching a file**. Routing onboarding through `GuardedPipeline.handle` would have put every onboarding answer through the topic gate, which refuses them all. The change keeps **one implementation of the derivation**: two would drift, and the one that drifted would be the one that missed a message. `Normaliser` stays package-private. The "do not modify guardrail" rule came from SPEC-012, where the point was that an *answering* feature needs no changes; a second reply path was never contemplated |
| **A new column on `V9` after the migration was written** (`editing_field`) | A correction must re-ask only the named field, so the draft has to remember which field that is (FR-025) | A `V10` would be the rule for a migration that had shipped. `V9` has never run in any environment, so editing it is editing an unreleased schema, not rewriting history |

The constitution's preamble describes the end state, in which answering is gated
by a paid subscription. This feature makes the gap between that and the preview
visible for the first time — a user who has given their birth details and cannot
ask a question. That is a product conversation for SPEC-018, and the spec states
it plainly rather than hiding it behind a vaguer message.
