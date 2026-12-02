/**
 * Turning what a user typed into a typed value (SPEC-017 FR-010, research §6).
 *
 * <p><b>This package is pure.</b> No Spring, no IO, no logging, and <b>no
 * clock</b>: where a parser needs today's date it arrives as a parameter, which
 * is what keeps every function here explicit-input-only and lets "not in the
 * future" be tested without freezing time globally.
 *
 * <p><b>It is also where this feature's specific risk concentrates</b>, which is
 * why it is a sub-package of its own — the same reason SPEC-012 split out
 * {@code llm/tools}. There, the question was what a model could reach. Here it is
 * narrower and sharper: this is the code that turns a stranger's typing into the
 * numbers every future reading rests on. A misread birth time produces a chart
 * that is <em>correct for the data it was given</em>, so no golden test and no
 * practitioner review can catch it. Keeping these classes pure and together makes
 * "what can misread a birth date?" a question you answer by listing a directory.
 *
 * <h2>Two rules</h2>
 *
 * <p><b>A parser proposes; it never admits.</b> Every result is a
 * {@link com.celestia.agent.onboarding.parse.Parsed} — either a value or a named
 * re-ask — and deterministic validation runs behind it (FR-011). Nothing here
 * throws for bad input, because bad input is the normal case.
 *
 * <p><b>Ambiguity is asked about, never resolved by convention.</b> {@code 12/8/90}
 * is two different dates, and this product's users would usually mean day-first —
 * so a preference would be right most of the time and silently wrong the rest,
 * producing exactly the invisible wrong chart described above. FR-013 and SC-005
 * forbid that trade, so an ambiguous reading returns
 * {@link com.celestia.agent.onboarding.parse.Parsed.Ask} carrying both readings.
 */
package com.celestia.agent.onboarding.parse;
