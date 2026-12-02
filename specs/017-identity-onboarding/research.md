# Phase 0 — Research: Identity & Onboarding

**Feature**: [spec.md](spec.md) · **Date**: 2026-11-30 · **Constitution**: v3.0.0

Eleven questions, each resolved. Where a decision rejected something, the
rejected option is recorded with the reason, because the next person to reach
this file will be reaching it to ask "why not the obvious thing?".

---

## §1 — Where the onboarding code lives, and what may be pure

**Decision**: a new package `agent/src/main/java/com/celestia/agent/onboarding/`,
with a pure sub-package `onboarding/parse/` holding the answer parsers.

**Rationale**: Constitution II names the pure modules exactly — `ephemeris`,
`core`, `geo`, `billing`, `guardrail` — and forbids Spring, database, network and
ambient clock in all of them. The flow reads and writes rows and is wired by
Spring, so it belongs in `agent`, which is where Spring belongs. The *parsers* are
pure functions of text, so they are kept in their own sub-package with no Spring
annotation and no clock of their own: a reference date arrives as a **parameter**
(see §6), which keeps them explicit-input-only without needing a module to prove
it.

**Alternatives considered**:

- **Parsers in `core`.** `geo.place.QueryNormalizer` is the precedent for pure
  text handling inside a pure module. Rejected because parsing an English date
  phrase is input handling, not KP domain knowledge; `core` is the toolkit and
  the engine, and widening it to hold message-format concerns makes the module
  boundary mean less.
- **A new pure module for parsing.** Rejected on the Governance clause — "added
  complexity carries the burden of proof" — and the burden is not met: an
  ArchUnit rule over a package achieves the same guarantee as a module for none
  of the build cost.

---

## §2 — The state machine: coded, not a framework

**Decision**: a plain `enum OnboardingState` plus a transition function in one
class. No Spring Statemachine, no library.

**Rationale**: Constitution VI requires onboarding to be a "coded finite-state
machine with explicit validation and confirmation steps". There are seven states
and one linear path with two loops (re-ask, disambiguate). A library would add a
dependency, a configuration DSL and a runtime graph to express what reads as one
`switch`, and the Governance clause puts the burden of proof on the addition.

**What this buys that matters**: the next question is computed from
`(state, validated answer)` and nothing else, so FR-003's "decided in code, never
by a model" is structural rather than promised, and an abandoned flow resumes by
reading one column.

**Alternatives considered**: Spring Statemachine — rejected as above. A `String`
state with ad-hoc comparisons — rejected because the column is already a
`VARCHAR(32)` that nothing validates, and the enum is what turns it into a closed
set (§3).

---

## §3 — Where the half-finished answers live

**Decision**: `app_user.onboarding_state` holds the position (the column already
exists); a **new `onboarding_draft` table**, one nullable row per user, holds the
answers collected but not yet confirmed.

**Rationale**: `birth_data` cannot hold a draft. Its schema is
`place_name NOT NULL`, `lat NOT NULL`, `lon NOT NULL`, `zone_id NOT NULL`,
`birth_utc NOT NULL`, with `uq_birth_data_user` — so a partially collected person
cannot be represented in it at all without making those columns nullable, which
would weaken the one table every chart is computed from in order to serve a state
nobody wants to keep. A separate all-nullable draft keeps `birth_data` meaning
*confirmed, complete, chartable*.

**What was already there, and what it cost**: `onboarding_state VARCHAR(32) NOT
NULL DEFAULT 'NEW'` has existed since SPEC-008's V1 migration and **nothing reads
it** — `AppUserEntity` exposes it as a bare `String`. This feature is what gives
it meaning. The default `'NEW'` is already the right initial state, so no backfill
is needed.

**Alternatives considered**:

- **Nullable columns on `birth_data` plus a `confirmed` flag.** Rejected above —
  and it would also put a draft inside the table the "forget me" delete and the
  chart cache both key on, so every reader would have to remember to filter.
- **A JSON blob on `app_user`.** Rejected: the draft holds a date, a time, a
  place query and a chosen candidate, all of which want typed columns and one of
  which (the place candidate list offered) is genuinely a list — and a JSON column
  on the identity table is where schemas go to die.

---

## §4 — Where onboarding is dispatched in the reply path

**Decision**: a new step **before** the entitlement check in `GuardedReplyHandler`,
guarded on the user's onboarding state, with the hostile half of the gate run
first.

The order becomes:

```text
0. hostile check   → REFUSED_HOSTILE (injection or oversize)? refuse. FR-032
1. onboarding?     → state != ONBOARDED → the FSM. No permit, no model,
                     no chart, no turn record. FR-034, FR-035, FR-036
2. entitlement     → denied? fixed message                     (unchanged)
3. non-text        → fixed message                             (unchanged)
4. acquire permit  → a turn begins here                         (unchanged)
5..9               → pre-fetch, gate, pipeline, clamp, record   (unchanged)
```

**Rationale**: FR-034. SPEC-012 FR-001 put entitlement "before anything else in
the reply path", and `GuardedReplyHandler.reply` implements exactly that — step 1
returns `NOT_OPEN_YET` for any non-allow-listed number. Leave it there and
onboarding is unreachable: every stranger gets the not-open message instead of a
first question. The amendment is narrow and is written into the spec: entitlement
runs before anything that **answers**, and onboarding answers nothing.

**Why the hostile check is step 0 and not inside the FSM**: it must apply to
every inbound message whatever path handles it (FR-032), and putting it once at
the top is the only arrangement where that is true by construction rather than by
each branch remembering.

**How the topic gate stays out of it**: `GuardedPipeline.gate(request)` returns a
`GateDecision` whose `Outcome` separates `REFUSED_HOSTILE` from
`REFUSED_OUT_OF_SCOPE`, and `Gate` maps **oversize to `hostile(...)`** — verified
at `Gate.java:87`. So acting on `REFUSED_HOSTILE` alone catches injection,
jailbreak and oversize while leaving `OFF_TOPIC` and `UNMATCHED` — the verdicts
that would refuse "Pune" — unconsulted. **No change to `guardrail`.**

**Alternatives considered**:

- **Onboarding inside `GuardedPipeline`.** Rejected: it is the guardrail's job to
  gate a message on its way to an answer, and `guardrail` is a pure module this
  feature has no business widening. SPEC-012 was built so the gate would not have
  to change again.
- **A separate `ReplyHandler` chosen by state.** Rejected: `ReplyHandler` is a
  single bean the worker resolves, and two implementations racing on who handles
  a message is a worse problem than one ordered method.

---

## §5 — The self-harm obligation on an onboarding reply

**Decision**: the onboarding path derives the self-harm signal itself and routes
its reply through the existing output stage.

**Rationale**: `GuardedPipeline`'s own Javadoc states the principle — the support
line is "owed on what the sender wrote and not on what the gate decided
(FR-015)" — and derives the signal for **every** message, allowed or refused. By
exactly that logic it is owed on an onboarding reply too, which is why the spec
gained **FR-032a** during this phase. SPEC-011's own review caught this defect
once already (a refused crisis message got no support line); repeating it in a
new path would be a known regression, not a new bug.

**Mechanism, all of it already public**: `Normaliser.normalise(text)` →
`SelfHarmSignal.of(normalised)` → `OutputStage.decorate(OutputRequest.refusal(
signal, recipientRef))`. Verified public in `guardrail`. Nothing new is needed and
nothing in `guardrail` changes.

**Alternatives considered**: prepending the support line in the onboarding code
from `FixedMessages` directly. Rejected — two places would then own the wording
and the ordering, and Constitution V says the wording is the product's and is
never restated.

---

## §6 — Parsing a date, a time and "I don't know"

**Decision**: `java.time` with an ordered list of accepted patterns, ambiguity
detected explicitly, and a reference date passed in as a parameter. No NLP
library, no model (FR-033).

**The rules**:

| Input shape | Result |
|---|---|
| `12 aug 1990`, `12 august 1990`, `aug 12 1990` | unambiguous date |
| `1990-08-12` (ISO) | unambiguous date |
| `12/8/1990` where **both** readings are valid dates | **ambiguous → ask** (FR-013) |
| `25/8/1990` where only one reading is a valid date | unambiguous date |
| two-digit year (`12/8/90`) | century resolved against the reference date, then the rule above |
| `4am`, `4 am`, `04:00`, `around 4 in the morning` | `04:00` |
| `4pm`, `16:00`, `4 in the evening` | `16:00` |
| `midnight`, `12am` | **ambiguous → ask** which day it begins or ends (FR-013) |
| `don't know`, `not sure`, `no idea` | time unknown (FR-014) |
| anything else | a named re-ask, state unchanged (FR-012) |

**Rationale**: every row above is a test case, and determinism (FR-010) means the
table *is* the specification — the same text always yields the same cell. The
reference date is a parameter rather than a clock read so the parsers stay pure
(§1) and so "not in the future" is testable without freezing time globally.

**Why the ambiguity rule is stated as "both readings valid"** rather than "prefer
day-first": the product's users are predominantly Indian and would mean day-first,
so a preference would be right most of the time — and silently wrong the rest,
producing a chart nobody can see is wrong. SC-005 forbids exactly that trade.

**Alternatives considered**:

- **A natural-language date library** (Natty, Chrono-style). Rejected: a new
  dependency whose behaviour on the ambiguous cases is its own choice rather than
  ours, when FR-013 requires those cases to be *asked about*. We would then be
  testing the library's conventions instead of stating ours.
- **A model for parsing.** Rejected by FR-033, which is a settled decision with
  its reasoning recorded in the spec's Clarifications.

---

## §7 — The place-lookup adapter: a new module

**Decision**: a new Maven module **`geo-opencage`**, depending on `geo`,
implementing `Geocoder`. `agent` depends on it. Its package is
**`com.celestia.geocoding.opencage`** — deliberately *outside* `com.celestia.geo..`.

**Corrected during implementation (T048).** The package was first written as
`com.celestia.geo.opencage`, which compiles and passes today's rules but is a
trap: `DeterminismArchitectureTest.PURE_PACKAGES` lists `com.celestia.geo..`, and
Constitution II declares `geo` pure with **"no network"**. An HTTP adapter inside
that namespace contradicts the principle in its own words and would break the
moment anyone adds the obvious missing rule — "no `java.net` in the pure
modules". `com.celestia.channel.whatsapp` is the precedent for an adapter taking
its own namespace rather than nesting under the domain it adapts.

**Rationale**: Constitution II names `geo` as pure — "no Spring, no database, no
network" — and SPEC-007 FR-011 says the HTTP implementation must live outside it.
Constitution IX puts adapters at the edge. The precedent is exact:
**`payments-razorpay` is its own module depending on the pure `billing`**, for the
same reason. `channel-whatsapp` is the same shape. A provider adapter gets a
module whose name says whose adapter it is, so that swapping providers is a
dependency change rather than an edit.

**What it does not change**: `GeocodeCache`, `CachingGeocoder`, `QueryNormalizer`,
`CandidateRanking`, `CoordinateQuery`, `PlaceCandidate`, `GeocodeResult` and
`FixtureGeocoder` all exist and are consumed unchanged. `JpaGeocodeCache` and the
`geocode_cache` table exist from SPEC-008. The new module supplies **one
implementation of one interface**.

**Alternatives considered**:

- **The adapter inside `agent`.** Tempting — `agent` already holds Spring and HTTP
  clients. Rejected because it makes "which provider do we use?" a question you
  answer by grepping an application module, and because the two existing provider
  adapters both took the module route; a third shape for the third adapter is
  drift.
- **Self-hosted Nominatim or Photon.** Already decided against in ADR-0013
  (2026-09-10) for v1, with migration named as the escape hatch if cost or terms
  bite. Not reopened here.

---

## §8 — The provider's terms, checked against the cache we already built

**Decision**: the existing cache is compliant **as built**. No expiry column, no
TTL, no change to `geocode_cache`.

**Established 2026-11-30** against OpenCage's own published documentation:

| Question | Answer | Consequence |
|---|---|---|
| May results be stored indefinitely? | **Yes** — "you can store the results as long as you like", and the same answer applies after an account is cancelled | `geocode_cache` having no expiry column is correct, not a latent breach (**FR-016f resolved**) |
| Rate limit | Free trial **1 request/second**, hard cap **2,500 requests/day** | One lookup per onboarding, cached by normalised query, so the cap binds on *distinct places*, not users. A sequential flow cannot exceed 1/s by itself |
| Quota exhausted | **HTTP 402** | A concrete status to map to FR-016e's "exhausted quota", distinct from a timeout and from an empty result |
| Attribution | Required; OSM data under ODbL, and per the OSMF guidance OpenCage cites, **"geocoding does not trigger the share-alike obligations of the ODbL"** | An obligation to discharge, but not one that constrains the cache or the data |

**The one thing left open, and it is small**: *where* attribution appears in a
chat product. There is no page footer in WhatsApp. Recommendation — put it on the
terms/privacy pages that **ADR-0022** already owes, not into every onboarding
reply, because a credit line repeated in a conversation is noise and Constitution
V says the product's own text is fixed and minimal. Recorded as an open item on
ADR-0013 rather than invented here.

**Why this was worth a research task**: FR-016f existed because ADR-0013 named
"ToS and caching constraints" as the cost of choosing a hosted provider, then made
the cache *required*, and never recorded the two being reconciled. Had the terms
gone the other way, the cache built in SPEC-008 would have been a licence breach
rather than an optimisation, and discovering that after launch would have been
expensive. It took one page.

---

## §9 — Receiving a tapped list row

**Decision**: extend `MessageContent` — a sealed interface in `channel-whatsapp` —
with an interactive-reply variant, and extend `InboundPayloadParser` to produce
it.

**Rationale**: the outbound half is already built
(`OutboundMessage.InteractiveListMessage` with `ListSection` and `ListRow`), but
`InboundPayloadParser` maps only `type == "text"` to `TextContent` and
**everything else to `UnsupportedContent`** — verified at lines 66–67. So a user
who taps a row today is answered "text only". FR-019 cannot hold without this, and
the built outbound half is useless without it.

**Whose module this is**: `channel-whatsapp` belongs to SPEC-009. The change is
additive — a new permitted subtype and one parser branch — and **ADR-0013 already
assigns this disambiguation UX here** ("Disambiguation UX (WhatsApp interactive
list) is part of SPEC-010", i.e. this feature under its old number), so the
assignment is inherited rather than claimed.

**Constraint to respect**: a WhatsApp interactive list carries **at most 10 rows**
across its sections, so the candidate list offered must be capped and the cap must
be a deliberate number rather than whatever the ranking returns. `CandidateRanking`
already orders them, so the cap is a `limit`, and "none of these" needs to be one
of the rows or a user whose town is 11th has no way forward.

**Alternatives considered**: a numbered text reply ("reply 1, 2 or 3") with no
channel change. Rejected as the *primary* mechanism because the outbound list is
already built and ADR-0013 chose it — but **kept as the fallback**, since a
selection can always also arrive as text and a user may simply type the name
again.

---

## §10 — Proving no model is involved

**Decision**: an ArchUnit rule — no class in `com.celestia.agent.onboarding..` may
depend on `com.celestia.agent.llm..` or on any chat-model package.

**Rationale**: SC-011 asks for zero model invocations across the onboarding
corpus. A runtime counter would prove it for the cases exercised; a dependency
rule proves it for **all** cases, including the ones nobody wrote a test for, and
it fails at build time rather than in a report. It is also cheaper than the
alternative and sits beside the two single-path rules it complements, in
`DeterminismArchitectureTest`.

**What it also buys**: the two existing rules name `GuardedPipeline` and
`OwnerAnswerer` as the only classes that may *invoke* a model, and confine Spring
AI to `agent.llm`. Adding the onboarding rule means a future developer who reaches
for structured-output parsing here gets a red build with the reason attached,
rather than discovering FR-033 by reading a spec they were not looking at.

**Alternatives considered**: a test asserting a counting `ChatModel` stub records
zero calls while the corpus runs. Rejected as strictly weaker — it proves the path
not taken today, not the path that cannot be taken.

---

## §11 — What an unentitled stranger can make the system spend

**Decision**: per-message work on the onboarding path is bounded to one hostile
check, one short parse, one or two row writes, and **at most one** provider call
that a repeat cannot repeat.

**Rationale**: FR-034 deliberately lets a sender who is not entitled reach a code
path, which is a new exposure and has to be priced. The bounds that make it safe
are each a requirement rather than a hope:

- **No turn permit** (FR-035), so no stranger can lock the owner out of a reading
  — the denial-of-service SPEC-012 FR-010b was positioned to prevent.
- **No model call** (FR-033), so the expensive resource is untouchable from here.
- **No chart before completion** (FR-036), so the ephemeris work is not reachable
  by someone who never finishes.
- **The durable cache keyed on the normalised query** (FR-016d), so repeating
  "Pune" costs one provider call ever, not one per message. Cost grows with
  distinct places, not with senders.

**What is still reachable, and accepted**: a stranger can cause row writes and, for
each genuinely new place name, one provider call against a 2,500/day cap. Rate
limiting per phone number is **SPEC-022**, named in the roadmap and not pulled
forward here; until then the cap is the backstop and the 402 is handled (§8). This
is recorded rather than solved because solving it here would mean building
SPEC-022's rate limiter inside an onboarding spec.
