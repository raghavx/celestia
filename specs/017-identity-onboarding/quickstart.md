# Quickstart — validating Identity & Onboarding

**Feature**: SPEC-017 · **Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

Each step says what it proves and which criterion it proves. Steps 1–5 need no
API key and no model. Step 6 needs a key and is the only thing that can prove
SC-001.

---

## Prerequisites

| Step | Needs |
|---|---|
| 1–3 | JDK 25 and the repo. Nothing else |
| 4 | a container runtime (Testcontainers, ADR-0008) |
| 5 | as step 4 |
| 6 | an OpenCage API key (ADR-0013) |

No model is needed by **any** step — that is the point of FR-033, and if a step
here ever appears to need one, something has gone wrong.

---

## 1. The default build

```bash
./mvnw -pl geo-opencage,agent -am test
```

**Expect**: green. The parsers, the state machine, the disambiguation and every
failure branch run against `FixtureGeocoder` and a stub HTTP server.

**Proves**: SC-004 (the parse corpus), SC-005 (no field ever defaulted), SC-006
(ambiguity asked about), SC-007 (no candidate auto-chosen), SC-012 (the
adversarial corpus and the self-harm line).

---

## 2. The parse table, as its own suite

```bash
./mvnw -pl agent test -Dtest=AnswerParsingTest
```

**Expect**: every row of research §6's table asserted in both directions — the
value it yields, or the named re-ask it yields.

**Proves**: SC-004 and SC-005. Watch specifically that `12/8/1990` **asks** and
`25/8/1990` does not, and that `midnight` asks. A build where those three pass
and nothing else changed is the parser behaving.

---

## 3. No model, by construction

```bash
./mvnw -pl agent test -Dtest=DeterminismArchitectureTest
```

**Expect**: green, including the new rule — no class in
`com.celestia.agent.onboarding..` may depend on `com.celestia.agent.llm..` or any
chat-model package.

**Proves**: SC-011. Then **try to break it**, as SPEC-012's quickstart step 3
instructs: add a field of a chat-model type to any onboarding class and confirm
the build goes red. A rule that cannot be shown to fail is not known to work.

---

## 4. The whole flow against a real database

```bash
./mvnw -pl agent verify -Dtest=OnboardingFlowIT
```

**Expect**: a new number walks consent → name → date → time → place → confirm,
and ends with exactly one `birth_data` row, a cached chart, and
`onboarding_state = 'ONBOARDED'` with the draft row gone.

**Proves**: SC-001's mechanical half (everything but a live lookup), SC-002
(consent before any detail), SC-003 (message count), SC-008 (resume after a
simulated restart), SC-013 (an onboarded user still gets the not-entitled reply).

**Check by hand while you are here**: that no turn record was written for any
onboarding message. A turn begins at the permit and onboarding takes none
(FR-035).

---

## 5. Correcting and forgetting

```bash
./mvnw -pl agent verify -Dtest=OnboardingEditIT,OnboardingForgetIT
```

**Expect**: a changed birth time updates `birth_data` and leaves **no** stale
chart reachable; an abandoned edit changes nothing; "forget me" on a
half-finished onboarding leaves zero draft rows and the same number can start
again from consent.

**Proves**: SC-009, SC-010.

---

## 6. A real town — the only step that proves SC-001

```bash
export CELESTIA_GEOCODER_API_KEY=...        # ADR-0013; never committed
./mvnw -pl geo-opencage test -Dtest=OpenCageGeocoderLiveIT -Dgeocoder.live=true
```

**Expect**: a corpus of real birth towns, including small ones, each resolving to
the right place or offering candidates containing it. The count that resolve to
nothing is **printed**, not asserted — it is a property of the provider's coverage
of Indian towns, and the number is the thing worth knowing.

**Proves**: SC-001, SC-014, SC-016 (run it twice and the second run makes zero
provider calls, including after a restart).

**Printed, not asserted, and the reason is the same as SC-008's**: this is a live
third-party service over a home connection. Failing a build when someone else's
API is slow teaches everyone to ignore a red bar.

---

## What none of this can prove

**That the questions read well to a stranger.** Every criterion above is
mechanical. Whether "which town were you born in?" is the right question, in the
right order, in language someone's parent would follow, is a human reading — the
same kind SPEC-010 T048 and SPEC-011 T043 still want, and the same kind SC-001's
astrology verdict needed. It belongs in `tasks.md` as an owner task, not here,
and it is the one thing that decides whether SC-003's four minutes is a real
number or an optimistic one.

**That the provider is good enough for the places this product's users were born
in.** Step 6 prints a coverage count; nobody has yet said what count is
acceptable. That judgement is also a task, not an assertion.
