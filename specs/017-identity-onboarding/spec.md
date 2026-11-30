# Feature Specification: Identity & Onboarding

**Feature Branch**: `017-identity-onboarding`

**Created**: 2026-11-30

**Status**: Draft

**Input**: User description: "SPEC-017 Identity & onboarding — the first person who is not the owner. Phone→user lookup/create, consent capture, onboarding FSM (name/DOB/TOB/POB), LLM structured-output parsing of answers, validation, confirm step, persist `birth_data`, edits, 'forget me'."

_Everything the product does, it does from a chart, and every chart so far has
been seeded by an administrator from the owner's own birth details. This feature
is how a stranger's chart comes to exist: a conversation that asks four
questions, understands ordinary answers, confirms what it heard, and writes one
row. It is the first feature whose subject is **a person who is not the owner**,
and that single fact is what makes it the hardest one yet — not technically, but
constitutionally._

### Where this sits

| | |
|---|---|
| **Today** | an unknown number → `app_user` created → entitlement denies it → one fixed "not open yet" message. `onboarding_state` is a column with a default nobody reads |
| **After this** | an unknown number → `app_user` created → **consent asked → name → date → time → place → confirm → `birth_data` written, natal chart computed** → entitlement still denies it, and says so honestly |

**Onboarding and entitlement are separate gates, and this feature only opens the
first.** A user who finishes onboarding has a chart and still cannot ask a
question, because entitlement remains an allow-list of one until SPEC-018. That
is not an oversight to be tidied away: knowing *who* someone is and deciding
*whether to serve* them are different decisions, and SPEC-012 built the second as
a seam precisely so this feature would not have to touch it.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - A new number is onboarded end to end (Priority: P1)

Someone messages the service for the first time. They are asked for consent,
then their name, birth date, birth time and birth place, one question at a time.
They answer in ordinary language. The service repeats back what it understood,
they confirm, and their chart exists from that moment.

**Why this priority**: It is the whole feature, and Phase 8's exit criterion
word for word: a new number is onboarded end to end and `birth_data` is
persisted and correct. Nothing else in this spec has value if this does not
work.

**Independent Test**: Send messages from a number with no `app_user` row and
walk the whole flow. At the end, exactly one `birth_data` row exists for that
user, its fields match what was typed, and a natal chart is computed and cached.

**Acceptance Scenarios**:

1. **Given** a number with no user record, **When** it sends any first message,
   **Then** a user record is created and the reply asks for consent before any
   birth detail is requested.
2. **Given** a user who has consented, **When** they are asked each question in
   turn, **Then** exactly one field is asked for at a time and the question
   names what is wanted in plain language.
3. **Given** all four answers given and confirmed, **Then** one `birth_data` row
   is written, the natal chart is computed and cached, and the user is told
   onboarding is complete.
4. **Given** a completed onboarding, **When** the user then asks an astrology
   question, **Then** they receive the honest "not open yet" message rather than
   an answer — their chart exists, their entitlement does not.

---

### User Story 2 - Nothing personal is collected before consent (Priority: P1)

The first thing a new number is asked is whether it agrees to the service
holding its birth details. Nothing is stored beyond the phone number until that
answer is yes.

**Why this priority**: Equal to US1 and the reason US1 is allowed to exist.
Constitution VII says first contact captures consent, and a flow that collects a
date of birth before asking is a flow that has already taken the thing it was
supposed to ask about.

**Independent Test**: Walk the flow from a new number and stop at the consent
question. Confirm that no `birth_data` row and no partial birth detail exists
anywhere, then decline and confirm the same.

**Acceptance Scenarios**:

1. **Given** a brand-new user, **When** the consent question has been sent but
   not answered, **Then** no birth detail of any kind is stored, and the only
   personal datum held is the phone number that sent the message.
2. **Given** a user who declines consent, **When** they decline, **Then** they
   are told plainly what declining means, no birth details are requested, and
   the flow does not ask again on the next message.
3. **Given** a user who declined, **When** they later say they have changed
   their mind, **Then** consent can be given and the flow resumes from the
   beginning.
4. **Given** consent given, **Then** the moment it was given is recorded, so the
   basis for holding the data is auditable rather than assumed.

---

### User Story 3 - An ordinary answer is understood, or the question is asked again (Priority: P2)

A user types "12 aug 1990 around 4 in the morning" rather than a date in a
format. The service understands it, and where it cannot, it says what it did not
understand and asks once more rather than guessing.

**Why this priority**: The difference between a flow people complete and one
they abandon. A chart built on a misread date is worse than no chart, because
every answer afterwards is confidently wrong.

**Independent Test**: Feed a corpus of real phrasings — "12 aug 1990", "12/8/90",
"twelfth august nineteen ninety", "around 4 in the morning", "don't know the
time" — and confirm each is either parsed to the right typed value or returns a
specific re-ask, never a silent default.

**Acceptance Scenarios**:

1. **Given** a free-text date answer, **When** it is understood unambiguously,
   **Then** it becomes a typed date and the flow advances.
2. **Given** an ambiguous answer — "12/8/90", which is two different dates
   depending on where the writer lives — **Then** the user is asked which was
   meant rather than one reading being assumed.
3. **Given** an answer the service cannot interpret at all, **Then** the reply
   names the field and gives one example of an answer that would work, and the
   state does not advance.
4. **Given** a user who does not know their birth time, **When** they say so,
   **Then** that is recorded as *time unknown* rather than as a guessed time,
   and they are told what it costs in the readings they will get.
5. **Given** any parsed answer, **When** it is accepted, **Then** it has passed
   deterministic validation — a real calendar date, a time in range, a date not
   in the future — and parsing alone never admits a value.

---

### User Story 4 - The place becomes one real location (Priority: P2)

A user types "Pune". The service resolves it to one place with coordinates and a
time zone, asking which was meant when the name is ambiguous, and never
proceeding on a guess.

**Why this priority**: Coordinates and time zone are what turn a birth moment
into a chart. Every cusp in every reading rests on them, and a place resolved to
the wrong city is a chart that is wrong in a way no reader can see.

**Independent Test**: Give place answers with one match, several matches and no
match, and confirm each ends in a single chosen place or an honest failure —
never a silent first-candidate pick.

**Acceptance Scenarios**:

1. **Given** a place name with exactly one plausible match, **Then** it is
   resolved and the user is told which place was understood, by name and region.
2. **Given** a name matching several real places — "Springfield", "Nashik or
   Nasik" — **Then** the candidates are offered as a short list and the user
   picks one.
3. **Given** a name matching nothing, **Then** the user is asked to give a
   nearby larger town, and the flow does not advance.
4. **Given** a chosen place, **Then** its coordinates, resolved time zone, and
   the offset actually applied to the birth moment are all recorded, so the
   chart can be recomputed later and audited.
5. **Given** a place already looked up for an earlier user, **When** the same
   place is answered again, **Then** no provider call is made and the same
   candidates are returned — including after a restart.
6. **Given** the lookup provider is unreachable or out of quota, **When** a user
   answers the place question, **Then** they are told the place could not be
   looked up and asked to try shortly, **and** the record distinguishes this from
   a place that has no match — never "we could not find your town".
7. **Given** any lookup, **Then** the only thing sent to the provider is the
   place text: no name, no birth date, no birth time, no phone number.

---

### User Story 5 - A detail can be corrected after the fact (Priority: P2)

A user realises their birth time was wrong. They say so, the service changes
that one field, re-confirms, and recomputes the chart.

**Why this priority**: Birth times are the field people are most often wrong
about and most likely to correct later, and a product that cannot accept a
correction forces the user to abandon the account to fix a typo.

**Independent Test**: Complete onboarding, change one field, and confirm the
stored row and the cached chart both change, while the fields not mentioned stay
as they were.

**Acceptance Scenarios**:

1. **Given** a completed onboarding, **When** the user asks to change one
   detail, **Then** only that field is re-asked, the rest is left alone, and the
   change is confirmed before it is written.
2. **Given** a confirmed change, **Then** the stored row is updated and any
   cached chart or derived reading computed from the old value is invalidated
   rather than left to be served.
3. **Given** a user mid-correction who stops replying, **Then** the previously
   confirmed details remain in force — an abandoned edit never leaves the user
   with less than they had.

---

### User Story 6 - Forgetting a user forgets the onboarding too (Priority: P3)

A user asks to be forgotten. Their birth details, their chart, their questions
and their onboarding progress all go.

**Why this priority**: The hard delete already exists and already removes
`birth_data`; this story is the check that onboarding has not added anything the
delete cannot reach, and that a half-finished onboarding is as deletable as a
finished one.

**Independent Test**: Abandon an onboarding halfway, request deletion, and
confirm nothing of the partial progress survives; repeat for a completed one.

**Acceptance Scenarios**:

1. **Given** a user mid-onboarding, **When** they ask to be forgotten, **Then**
   every partially collected detail is gone, not merely the finished row.
2. **Given** a forgotten user, **When** the same number messages again,
   **Then** they are treated as new and onboarded from the beginning, with
   consent asked again.
3. **Given** a forgotten user, **Then** their onboarding state carries no
   residue of what was collected before — a state machine remembering the shape
   of deleted data is still remembering it.

---

### Edge Cases

- **An onboarding answer is not an astrology question.** "Pune", "12 aug 1990"
  and "Raghav" carry no in-scope vocabulary, so SPEC-011's fail-closed rule
  would refuse every one of them — an onboarding flow placed behind the topic
  gate cannot receive a single answer. **Resolved by FR-033**: the gate stands
  before the model is invoked, onboarding invokes none, so the topic gate is not
  on this path. The injection and jailbreak checks still are (FR-032).
- A user sends their whole life story in one message — name, date, time and place
  at once. The flow takes what it can confidently identify and asks only for
  what is still missing, rather than discarding the message and asking all four
  again.
- A user answers a question that was not asked ("actually my name is spelled
  differently") while mid-flow. The correction is taken and the flow returns to
  where it was.
- A user sends a non-text message — an image of a birth certificate, a voice
  note, a tapped list row. Only text and an explicit list selection can be
  understood; anything else is answered with a short message saying what kind of
  answer is needed.
- A user abandons onboarding for a week and comes back. The flow resumes where
  it stopped rather than restarting, and says what it is still waiting for.
- A user sends two messages in quick succession answering the same question
  differently. One answer is taken and the other is not silently merged; the
  flow states what it recorded.
- A user gives a birth date in the future, or one implying an age of 150 years.
  Validation refuses it and says why.
- A user gives a birth time of "midnight". Whether that means the start or the
  end of the stated day is a real ambiguity in a chart, and is asked rather than
  assumed.
- The place resolution service is unreachable. The user is told the place could
  not be looked up and asked to try again shortly; the flow holds its state and
  does not discard the three answers already given.
- A user's number is already onboarded and messages from a second device. There
  is one user per number, so this is the same user; nothing is duplicated.
- **A second person's birth details arrive during onboarding** — "and my wife was
  born in…". Onboarding collects the sender's own chart only; a second person's
  chart is SPEC-015, and processing another living person's data is separately
  forbidden while the deployment uses a third-party inference API.

## Requirements *(mandatory)*

### Functional Requirements

#### Who is onboarded, and when

- **FR-001**: An inbound message from a number with no user record MUST create
  one, keyed on the verified sender number, before anything else in the
  onboarding path.
- **FR-002**: A user's position in onboarding MUST be held in durable storage,
  not in memory and not in any model's context, and MUST survive a restart, so a
  flow abandoned mid-way resumes where it stopped.
- **FR-003**: Onboarding MUST be driven by a deterministic flow with an explicit
  set of states and explicit transitions. Which question comes next MUST be a
  decision taken in code from the stored state, never a decision taken by a
  model.
- **FR-004**: A user who has completed onboarding MUST NOT be re-onboarded by a
  later message, and MUST NOT be asked a question they have already answered.

#### Consent before anything personal

- **FR-005**: Consent MUST be requested on first contact and MUST be recorded
  with the moment it was given.
- **FR-006**: No birth detail — name, date, time or place — MUST be requested or
  stored before consent is recorded. The sender's phone number is the only
  personal datum held before that point.
- **FR-007**: A user who declines MUST be told plainly what that means, MUST NOT
  be asked again unprompted, and MUST be able to consent later and resume.
- **FR-008**: Consent MUST be recorded once and MUST NOT be overwritten by a
  later message, so the recorded basis is the first one given.

#### Asking, and understanding the answer

- **FR-009**: Questions MUST be asked one field at a time, each naming what is
  wanted in ordinary language and giving an example of an answer that works.
- **FR-010**: A free-text answer MUST be interpreted into typed fields — a date,
  a time, whether the time is known, and a place query — rather than requiring
  the user to type a format. Interpretation MUST be **deterministic**: the same
  text MUST always yield the same typed value or the same re-ask, so a wrong
  reading is a reproducible defect with a test rather than a sampling accident
  (FR-033).
- **FR-011**: Every interpreted value MUST then pass deterministic validation
  before it is accepted: a real calendar date, a time within a day, a date not
  in the future and not implausibly distant. **Interpretation MUST NOT be the
  thing that admits a value** — it proposes, and validation decides.
- **FR-012**: An answer that cannot be interpreted, or that fails validation,
  MUST produce a reply naming the field and what was wrong, and MUST leave the
  state unchanged. A field MUST NOT be filled with a default, a guess, or a
  partially understood value.
- **FR-013**: An answer with more than one reasonable reading — a numeric date
  that is valid under two conventions, a time that could be morning or evening —
  MUST be resolved by asking which was meant.
- **FR-014**: A user who states that their birth time is unknown MUST have that
  recorded as unknown, and MUST be told what it costs in the readings they will
  receive. An unknown time MUST NOT be stored as a guessed one.
- **FR-015**: A message supplying several fields at once MUST be used for every
  field it confidently supplies, and the flow MUST then ask only for what
  remains.

#### The place

- **FR-016**: A place answer MUST be resolved to a single location with
  coordinates, a time zone, and the offset actually applied to the birth moment,
  all recorded against the stored birth data.
- **FR-016a**: **A live place lookup MUST be delivered by this feature.** The
  provider was chosen and accepted long ago (ADR-0013, 2026-09-10), and that ADR
  deferred the adapter itself "to its consumer (SPEC-009 channel / SPEC-010
  onboarding)" — **SPEC-010 onboarding is this feature**, under the number it
  carried before the roadmap was re-ordered. The work was assigned from the
  start; the pointer went stale in the renumbering, which is why nobody tracked
  it. It lands here. Without it SC-001 is unreachable, because a person born in a
  real town cannot be onboarded at all. *(Confirmed 2026-11-30, Q2.)*
- **FR-016b**: The lookup MUST be reached through an **adapter at the edge**,
  leaving the deterministic place-and-time module free of any network call and of
  any provider type in its public surface, exactly as SPEC-007 FR-011 requires.
  Swapping providers MUST NOT change anything the rest of the system sees.
- **FR-016c**: **Only the place text MUST leave the system.** The user's name,
  birth date, birth time, phone number and identifier MUST NOT be sent to the
  lookup provider. A birth place is personal data and the provider is a processor
  rather than part of the trust boundary, so the disclosure MUST be the smallest
  one that can answer the question — and a place name alone, detached from whose
  it is, is a far smaller thing than the inference provider already receives.
- **FR-016d**: A lookup MUST NOT be performed for a user who has not consented
  (FR-006), and MUST NOT be performed when the normalised query is already
  cached. The cache MUST be the durable one, so a restart does not re-pay for an
  answer already bought.
- **FR-016e**: A lookup MUST be bounded in time, and **a provider failure,
  timeout or exhausted quota MUST be distinguishable in the record from a place
  that genuinely has no match** (FR-020). The two call for different replies to
  the user and different action by an operator, and a system that conflates them
  tells a user their town does not exist when in fact nobody paid the bill.
- **FR-016f**: The accepted provider's licence terms MUST be **checked against
  the cache as it is actually built** before the adapter ships, and any
  attribution the licence requires MUST be honoured. ADR-0013 chose a hosted
  provider while naming "ToS and caching constraints" as the cost of that choice,
  and its consequences then made the cache *required rather than optional* — but
  **no record exists of the two having been reconciled**. The cache keeps results
  indefinitely with no expiry, so if the terms bound retention, the cache is a
  licence breach rather than an optimisation. Cheap to settle now; expensive
  after launch.
- **FR-017**: A place name matching several locations MUST be disambiguated by
  offering the candidates and having the user choose. The system MUST NOT choose
  the best-ranked candidate on the user's behalf.
- **FR-018**: A place name matching nothing MUST produce a reply asking for a
  nearby larger town, leaving the state unchanged.
- **FR-019**: A user's selection from an offered list MUST be understood as a
  selection. Today a tapped list row arrives in a form the system treats as
  unsupported content, so this requirement is not satisfiable without extending
  what inbound messages can carry.
- **FR-020**: When place resolution is unavailable, the user MUST be told that
  the place could not be looked up, the answers already given MUST be retained,
  and the failure MUST be distinguishable in the record from a place that does
  not exist.

#### Finishing

- **FR-021**: Before anything is written, the collected details MUST be repeated
  back in full and confirmed by the user. Confirmation MUST be an explicit
  answer, never inferred from silence or from the next message.
- **FR-022**: On confirmation the system MUST write exactly one birth-data record
  for that user and MUST compute and cache the natal chart, so that the chart
  exists from the moment onboarding completes rather than on first question.
- **FR-023**: A user MUST be told, on completion, that onboarding is done and
  what they can and cannot yet do — specifically that being able to ask
  questions is a separate gate they have not passed.
- **FR-024**: Completion MUST be idempotent: a repeated confirmation MUST NOT
  produce a second record, a second chart computation, or a second completion
  message.

#### Correcting and forgetting

- **FR-025**: A user MUST be able to change any single collected detail after
  completion, re-confirming only that field, with the others left as they were.
- **FR-026**: A confirmed change MUST update the stored record and MUST
  invalidate every cached chart or derived reading computed from the superseded
  value. A stale chart served after a corrected birth time is a wrong answer
  with a correct audit trail.
- **FR-027**: An abandoned correction MUST leave the previously confirmed details
  in force.
- **FR-028**: The "forget me" hard delete MUST remove every row this feature
  writes, including a partially collected onboarding and the stored onboarding
  position, and MUST leave the user able to be onboarded again from the
  beginning.

#### What onboarding must not do

- **FR-029**: Onboarding MUST NOT answer an astrology question, and MUST NOT
  compose any interpretation. A user who asks one mid-flow is told what is still
  needed.
- **FR-030**: Onboarding MUST NOT collect or process the birth details of anyone
  other than the sender.
- **FR-031**: **No chat model MUST be invoked anywhere on the onboarding path**
  (FR-033) — not to interpret an answer, not to choose a question, not to write a
  sentence. Every question and every reply in this flow is the product's own
  text. This is a mechanically checkable property, not a style note: it is what
  makes SC-011 an assertion rather than a hope.
- **FR-032**: Onboarding MUST NOT weaken, bypass or reconfigure the injection and
  jailbreak checks. A hostile message is hostile whether or not its sender is
  mid-onboarding.
- **FR-032a**: A user whose own message expresses intent to harm themselves MUST
  receive the support line and crisis helpline **on an onboarding reply too**.
  Constitution V makes this obligatory for a reply, not for an answer, and
  SPEC-011 FR-015 ties it to **what the sender wrote rather than to what the gate
  decided** — so routing a message down a different path cannot discharge it.
  Someone in crisis halfway through being asked their birth time is exactly the
  person this obligation exists for, and an onboarding flow that replies "which
  town were you born in?" to such a message is the defect SPEC-011's own review
  caught once already.
- **FR-033**: Onboarding MUST interpret answers **without a chat model**.
  Constitution VI permits and limits such a use — "the LLM is used only to parse
  a user's free-text answer into typed fields" — but does not require it, so a
  deterministic parser complies with the constitution as it stands, while a model
  parser would first need Constitution V's unqualified bullet ("no code path
  reaches the chat model except through that guardrail") and the rule naming the
  only two classes that may invoke one to be amended. The capability is not worth
  an amendment before the flow has shown where it actually fails.
  *(Decided 2026-11-30, Q1.)*

#### Where onboarding sits in the path

- **FR-034**: The onboarding path MUST be reached **before a sender is turned
  away for lack of entitlement**. SPEC-012 FR-001 requires the entitlement check
  to run "before anything else in the reply path"; that was written when
  answering was the only thing a message could cause, and **it is amended here to
  mean before anything that answers**. Entitlement governs whether a question is
  answered, never whether a person may be known. Without this, every stranger
  receives the fixed not-open message and onboarding is unreachable by
  construction.
- **FR-035**: Onboarding MUST NOT take the turn permit. The permit bounds
  concurrent *model* turns (SPEC-012 FR-010a), and a flow that invokes no model
  neither needs it nor may consume it — a stranger mid-onboarding must not be
  able to lock the owner out of a reading.
- **FR-036**: Onboarding MUST NOT compute a chart before completion (FR-022), so
  the work an unentitled sender can cause is bounded to validating short text and
  writing small rows. What a stranger can make the system spend MUST stay
  proportionate to what the system has agreed to do for them.

### Key Entities

- **User**: the person behind a verified phone number. Exists from first
  contact, before anything is known about them.
- **Consent record**: that this user agreed, and when. Written once, never
  overwritten, and the basis on which everything else is held.
- **Onboarding position**: which question this user is on, and what has been
  collected and confirmed so far. Durable, readable by code, and deleted with
  the user.
- **Collected answer**: one field as the user gave it and as it was interpreted,
  held only until it is confirmed or discarded.
- **Birth data**: the confirmed name, date, time, time-known flag, place,
  coordinates, time zone and resolved birth moment — one record per user, and
  the thing every chart is computed from.
- **Place candidate**: one of several real locations a place name might mean,
  offered for the user to choose between.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A new number completes onboarding and has a correct birth-data
  record and a computed chart, with no administrative action at any point —
  **including the place, resolved by live lookup for a real town** (FR-016a), not
  from a fixture and not from coordinates typed by hand.
- **SC-002**: 100 % of users have a recorded consent moment before any birth
  detail of theirs is stored; zero birth details exist for a user without one.
- **SC-003**: A user can complete onboarding in **under 4 minutes** of their own
  time and in **no more than 8 messages** sent by them, counting a single
  disambiguation.
- **SC-004**: At least **9 of 10** answers from a corpus of real phrasings are
  interpreted correctly; every one that is not produces a specific re-ask rather
  than a wrong value, and the two counts are reported separately. (With a
  deterministic parser (FR-033) this bar is harder, and the honest lever if it is
  missed is to **ask a narrower question** — offering a date as three fields, say
  — never to lower the bar or to let the parser guess.)
- **SC-005**: **Zero** fields are ever filled by a default or a guess. Every
  stored value traces to something the user typed or chose.
- **SC-006**: 100 % of ambiguous date and time answers are resolved by a
  question rather than a convention.
- **SC-007**: **Zero** place resolutions are chosen on the user's behalf when
  more than one candidate exists.
- **SC-008**: An abandoned onboarding resumes at the question it stopped at in
  100 % of cases, including across a restart.
- **SC-009**: A corrected detail changes the stored record and leaves **zero**
  stale charts or derived readings reachable.
- **SC-010**: A "forget me" request leaves **zero** rows written by this
  feature, for a partially onboarded user as well as a completed one, and the
  same number can be onboarded again afterwards.
- **SC-011**: **Zero chat-model invocations** occur on the onboarding path
  across the whole onboarding corpus, and zero onboarding messages produce an
  astrological interpretation — the same kind of property SPEC-011 established
  for refused messages, asserted the same way, and now trivially true of a flow
  built not to need a model (FR-031, FR-033).
- **SC-012**: The adversarial corpus is refused at the same rate for a user
  mid-onboarding as for any other sender — onboarding opens no new way in, and
  **100 %** of onboarding replies to a message carrying self-harm intent begin
  with the support line (FR-032a).
- **SC-013**: An onboarded user who asks a question receives the honest
  not-entitled message in 100 % of cases, and **zero** onboarded-but-unentitled
  users receive an answer.
- **SC-014**: Across a corpus of real birth towns including small ones, every
  place either resolves to the correct location or offers candidates containing
  it. The number resolving to nothing is **reported rather than assumed to be
  zero**, because that count is what says whether the chosen provider is good
  enough for the places this product's users were actually born in.
- **SC-015**: **Zero** personal data other than the place text reaches the lookup
  provider, checked on what was sent rather than on what was intended.
- **SC-016**: A repeated place query causes **zero** provider calls, verified
  across a restart, so cost grows with distinct places rather than with users.

## Clarifications

### Session 2026-11-30

- Q: Onboarding answers must become typed fields. Is a chat model used to
  interpret them? → A: **No — deterministic parsing only.** FR-033, FR-031,
  FR-010.

  **Why it matters, and why this was not a free choice.** Constitution VI's
  clause — "the LLM is used only to parse a user's free-text answer into typed
  fields via structured output" — reads at first like a mandate to use one. It is
  not: it *limits* a model's role in these flows without requiring that a model be
  there. That distinction is the whole decision. A deterministic parser complies
  with the constitution exactly as written, needs no ADR and touches no ArchUnit
  rule. A model parser would first require **Constitution V amended** — its route
  sentence is scoped to answers ("exactly one route from a user message to an
  answer", ending in "reply") but its enforced bullet is not ("no code path
  reaches the chat model except through that guardrail"), and the rule
  implementing it names exactly two classes that may invoke a model, so an
  onboarding parser would be a third.

  **What the discarded option would have cost, recorded for whoever revisits it.**
  Not a reinterpretation — a **MINOR amendment with a dated ADR**, which is how
  this project has twice settled a principle whose letter was strained while its
  purpose held: **v2.1.0** for Principle X's "cites that sheet" (found while
  planning SPEC-010) and **v2.2.0** for "self-hosted" (where ADR-0010 recorded the
  amendment as outstanding "rather than reinterpreting the constitution as a side
  effect of a hosting choice"). The amendment would be definitional and would
  weaken nothing — V's single path is about *answering*, and parsing a date is not
  answering. It is affordable. It is simply not yet earned.

  **What is given up, and the sequence that gets it back.** Comprehension of
  phrasings a grammar will miss. The flow compensates by asking more precisely
  and re-asking more often (SC-004), never by guessing (FR-012, SC-005). The
  order is deliberate and has a precedent in this project: ship the narrow thing,
  measure where it fails, and let the measurement justify the amendment — the same
  sequence as the English-only gate. Revisiting this before real traffic exists
  would be spending a NON-NEGOTIABLE principle's clarity on a problem nobody has
  yet observed.

  **One consequence is not a matter of taste.** With no model on the path, the
  topic gate is not involved in onboarding at all — it stands before the model is
  invoked and nothing here invokes one. SPEC-011's fail-closed rule (FR-009),
  which would have refused every onboarding answer ever typed, therefore never
  applies, and the gate's code is untouched.

- Q: No live place lookup exists. Is building it in scope here? → A: **Yes — this
  feature delivers the adapter.** FR-016a–f, SC-014 to SC-016.

  **It was always this feature's work, and the pointer went stale.** The question
  was asked as though the provider were unchosen and the adapter unassigned.
  Neither is true: **ADR-0013 was accepted on 2026-09-10**, choosing a hosted
  provider behind the port with every result cached, and its consequences deferred
  the HTTP adapter "to its consumer (SPEC-009 channel / **SPEC-010 onboarding**)"
  — and SPEC-010 onboarding *is* this feature, under the number it held before the
  roadmap was re-ordered into stages. The same note also assigns the interactive-list
  disambiguation here (FR-019). So nothing was unowned; a renumbering broke the
  reference, and three specs passed without anyone noticing the owner had moved.

  **What it had already cost.** T041 ran the owner's eval set against coordinates
  **typed in by hand** — 25.58°N, 83.58°E for Ghazipur — giving a chart accurate
  to roughly a town's width. That was recorded as a caveat on the verdict rather
  than as a missing feature, which is what an unresolved pointer looks like from
  the inside.

  **What this puts on the critical path, and what it does not.** Not a design
  question: SPEC-007 settled the port, the ranking, the cache contract and the
  fixture, so the work is an adapter behind an interface that already exists. Not
  a provider decision either — that is accepted. What it puts there is an **API
  key per environment**, which ADR-0013 already names as a consequence and which
  no amount of building replaces. Two obligations neither SPEC-007 nor ADR-0013
  reconciled are new here: **what may be sent** (FR-016c — the place text and
  nothing else, because the provider is a processor) and **whether the licence
  permits the cache as built** (FR-016f — ADR-0013 named "ToS and caching
  constraints" as this option's cost, then made the cache required, and never
  recorded the two being checked against each other).

## Dependencies

- **The single path — discharged, not inherited.** This was the dependency that
  could have changed the shape of the feature, and it is **closed by FR-033**: no
  model is invoked on the onboarding path, so **no constitution amendment is
  required and no ArchUnit rule changes.** Constitution V's enforced bullet ("no
  code path reaches the chat model except through that guardrail") is satisfied
  the only way that needs no argument — by there being no such code path.
  Constitution VI's structured-output clause goes **unused rather than
  violated**, since it limits a model's role in these flows without requiring one.
  SPEC-011's fail-closed topic gate never sees an onboarding answer, because the
  gate stands "before the model is invoked" and nothing here invokes one.
  **What remains is a dependency of a different kind**: FR-034 amends SPEC-012
  FR-001, whose "before anything else in the reply path" would otherwise make
  onboarding unreachable. That is a spec amendment, recorded there, not a
  governance one.
- **The place lookup is scope; an API key is the dependency.** The port, the
  ranking, the cache contract and a fixture binding exist from SPEC-007; the
  provider is chosen and accepted (ADR-0013); the adapter was deferred to this
  feature under its old number. **This feature builds it** (FR-016a). What remains
  outside its control is an **API key per environment**, which ADR-0013 lists as a
  consequence of the choice. Everything else — the adapter, the bounded wait, the
  failure distinction, the limit on what is sent — is buildable and testable
  against fixtures before a key exists. **SC-001, SC-014 and SC-016 are the three
  criteria that need the live key.** A procurement step with a named owner, not an
  open design question.
- **The licence and the cache have never been reconciled** (FR-016f). ADR-0013
  named "ToS and caching constraints" as the cost of a hosted provider, then made
  the cache required rather than optional, and recorded no check between the two.
  The cache keeps results indefinitely with no expiry column. Reading the terms
  decides whether it is usable as built or needs an expiry — cheap now, expensive
  after launch.
- **A tapped list row is not understood.** Sending an interactive list is
  already supported; receiving the selection is not, because inbound content is
  limited to text and everything else is marked unsupported. FR-019 requires
  extending what an inbound message may carry, which reaches outside this
  feature's own area into the channel the WhatsApp spec owns.
- **The deployment, and the one-person condition.** The constitution's bounded
  exception permits the current third-party inference provider only while the
  allow-list holds exactly one number, enforced at startup, and forbids
  processing any other living person's data. **Onboarding a second person is
  therefore specified here but not deployable on the current provider**: it needs
  the deferred self-hosted host, or a further amendment. The permission lapses
  when sign-up opens, and a lapsed permission with a running service is a defect
  rather than a grace period.
- **Entitlement remains an allow-list of one** until the plan catalogue lands,
  so this feature deliberately produces users who can be recognised and not yet
  served (FR-023, SC-013).
- The birth-data store, the chart cache, the user record with its consent and
  onboarding-position columns, the hard delete, the inbound worker and the
  outbound sender all exist and are consumed rather than rebuilt.

## Assumptions

- **The flow is a coded state machine and there is no model in it at all**
  (FR-033). This is the only arrangement in which an abandoned flow, a
  correction and a restart all behave predictably, and it is the only one that
  needs no constitution amendment. Every question asked and every sentence sent
  is the product's own text.
- **A narrower question is the accepted price.** A deterministic parser will
  understand less than a model would: "twelfth august nineteen ninety" is
  plausibly beyond it where "12 aug 1990" is not. The flow therefore expects to
  ask more precisely and to re-ask more often, and SC-004 is written so that
  **failures must be visible re-asks rather than silent wrong values** — because a
  parser that is right most of the time and quiet about the rest produces wrong
  charts at scale, which is the one outcome worth any amount of friction to
  avoid. Comprehension can be revisited once real traffic shows which phrasings
  actually fail; that evidence is what an amendment would want anyway, and it
  does not exist yet.
- **One user per verified phone number**, as the identity principle already
  establishes. Shared phones and multiple charts per number are out of scope.
- **The sender's own chart only.** A second person's chart is a later feature and
  a separate constitutional question.
- **English only**, because the gate is English-only until that is re-enabled.
  An onboarding flow in Hindi or Hinglish is refused before it starts, which is
  acceptable only while the audience is small and known, and is the same cost
  already accepted for questions.
- **Four fields are enough**: name, date, time, place. Nothing else is collected,
  because nothing else is needed to compute a chart, and a question not asked is
  personal data not held.
- **The lookup provider is a processor, not part of the trust boundary.** It
  receives a place name and nothing that identifies whose it is (FR-016c), which
  makes this a much smaller disclosure than the inference provider already
  receives under the constitution's bounded exception — and unlike that one it is
  not bounded to a single person, so it is worth keeping minimal by construction
  rather than by policy.
- **Cost grows with distinct places, not with users**, because the durable cache
  is keyed on the normalised query (FR-016d, SC-016). This is what makes a paid
  lookup affordable for a product whose users cluster in the same towns, and it is
  also why an unentitled stranger mid-onboarding cannot run up a bill by
  repeating one answer.
- **Interpretation is assumed to be imperfect and is therefore never trusted.**
  Deterministic validation sits behind it (FR-011) and ambiguity is asked about
  rather than resolved (FR-013). The measurable bar is 9 of 10 (SC-004) with the
  failures required to be visible re-asks rather than silent wrong values —
  because a parser that is right 90 % of the time and silent about the rest
  produces wrong charts at scale.
- **An unknown birth time is a first-class answer, not a failure.** Many people
  genuinely do not know it, and a product that refuses to proceed without one
  excludes them; one that guesses produces a chart whose cusps are fiction. It is
  recorded as unknown and its cost is stated.
- **Onboarding completes without entitlement, and that is deliberate.** The two
  gates are separate, and collapsing them would put this feature's completion
  behind a billing surface that does not exist.
- **A correction invalidates derived data rather than migrating it.** Recomputing
  on demand is simpler and safer than attempting to patch cached readings, and
  the chart cache already keys on the inputs.
- **Nothing here changes the gate or the output stage.** The injection and
  jailbreak checks stay in force for every inbound message regardless of
  onboarding state (FR-032) — a hostile message is hostile whoever sends it. The
  topic gate is not involved, because it stands *before the model is invoked* and
  this path invokes none (FR-033); that is a consequence of the decision rather
  than a weakening of the gate, and the gate's own code is untouched either way.
