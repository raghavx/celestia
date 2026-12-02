/**
 * Identity and onboarding (SPEC-017): phone to user, consent, and the four
 * questions a chart is computed from.
 *
 * <p><b>Three rules hold in this package, and none of them is obvious. Read them
 * before changing anything here.</b>
 *
 * <h2>1. No chat model, anywhere on this path (FR-033)</h2>
 *
 * Answers are parsed <em>deterministically</em>. This is not a performance choice
 * or a preference — it is what keeps the feature inside the constitution as
 * written. Principle VI <em>permits and limits</em> a model's role in these flows
 * ("the LLM is used only to parse a user's free-text answer into typed fields")
 * but does not require one; Principle V's enforced bullet — "no code path reaches
 * the chat model except through that guardrail" — and the two ArchUnit rules
 * naming {@code GuardedPipeline} and {@code OwnerAnswerer} as the only permitted
 * callers would both have to be amended before a third caller could exist here.
 *
 * <p>A third ArchUnit rule forbids this package from even <em>depending</em> on
 * {@code com.celestia.agent.llm..}, so reaching for structured-output parsing
 * fails the build rather than the review. If comprehension turns out to matter
 * more than the amendment costs, that is a dated ADR and a version bump — the way
 * v2.1.0 and v2.2.0 settled their own strained principles — not an edit here.
 *
 * <h2>2. The state lives in the database, never in a model's memory</h2>
 *
 * {@code app_user.onboarding_state} holds the position and {@code onboarding_draft}
 * holds the answers collected but not yet confirmed. Which question comes next is
 * computed from {@code (state, validated answer)} and nothing else (FR-003), which
 * is what makes an abandoned flow resume by reading one column rather than by a
 * recovery procedure.
 *
 * <p>Two consequences are structural rather than promised: every answer that fails
 * to parse or validate is a <b>self-loop</b>, so the state cannot advance on an
 * unvalidated value; and the draft row is created <b>when consent is recorded</b>,
 * so there is nowhere to put a birth detail before permission exists (FR-006).
 *
 * <h2>3. Every user-facing string is the product's own</h2>
 *
 * All of them live in {@link com.celestia.agent.onboarding.OnboardingMessages}, in
 * one file, so the wording can be reviewed as wording. Nothing here generates a
 * sentence. The self-harm support line and the advisory sentences remain the
 * guardrail's (Constitution V) and are consumed through the output stage, never
 * restated — including on an onboarding reply, because that obligation turns on
 * what the sender wrote and not on which path handled it (FR-032a).
 */
package com.celestia.agent.onboarding;
