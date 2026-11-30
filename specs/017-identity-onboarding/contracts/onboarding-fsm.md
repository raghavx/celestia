# Contract — the onboarding flow

**Feature**: SPEC-017 · **Spec**: [../spec.md](../spec.md) · **States**: [../data-model.md](../data-model.md)

What `agent.onboarding` exposes, and the guarantees a caller may rely on.

## Java surface

```java
package com.celestia.agent.onboarding;

/** The closed set of positions. app_user.onboarding_state holds its name(). */
public enum OnboardingState {
    NEW, AWAITING_CONSENT, DECLINED,
    AWAITING_NAME, AWAITING_BIRTH_DATE, AWAITING_BIRTH_TIME,
    AWAITING_BIRTH_PLACE, AWAITING_PLACE_CHOICE, AWAITING_CONFIRMATION,
    ONBOARDED,
    AWAITING_EDIT_VALUE, AWAITING_EDIT_CONFIRMATION;

    public boolean isComplete();   // ONBOARDED
    public boolean isTerminal();   // ONBOARDED or DECLINED
}

/** One step of the flow. The only entry point. */
public interface OnboardingFlow {

    /**
     * Advances the flow by one message and returns what to send.
     * Never null. Never throws for bad input — an unparseable answer is a
     * re-ask, not an exception (FR-012).
     */
    OnboardingStep advance(AppUserRef user, OnboardingInput input, SelfHarmSignal selfHarm);

    /** Whether this user still needs the flow at all. */
    boolean applies(AppUserRef user);
}

/**
 * One message, as the flow needs to see it. Two shapes, because the flow must
 * tell them apart: free text is parsed, a tapped row resolves against the
 * candidates the draft recorded (FR-019). Amended from `String text` during
 * implementation — keeping the channel's own MessageContent out of the signature
 * lets the flow be tested without constructing a WhatsApp payload.
 */
public sealed interface OnboardingInput {
    record Text(String body) implements OnboardingInput {}
    record Selection(String id) implements OnboardingInput {}   // the ListRow id we sent
}

/** What one step produced. */
public record OnboardingStep(
        OutboundMessage reply,      // text, or an interactive list for a choice
        OnboardingState before,
        OnboardingState after,
        Completion completion) {

    public enum Completion { IN_PROGRESS, COMPLETED, DECLINED }

    public boolean advanced();      // before != after
}
```

## Guarantees

| # | Guarantee | Requirement |
|---|---|---|
| 1 | `advance` invokes **no chat model**, directly or transitively. Enforced by an ArchUnit rule on the package, not by review | FR-031, FR-033, SC-011 |
| 2 | `advance` takes **no turn permit** and never blocks on one | FR-035 |
| 3 | `advance` computes **no chart** unless it returns `COMPLETED` | FR-036 |
| 4 | An answer that fails to parse or validate leaves `after == before` | FR-012 |
| 5 | Every reply is the product's own fixed or templated text. Nothing user-facing is generated | FR-031 |
| 6 | `advance` is idempotent at `AWAITING_CONFIRMATION`: a second "yes" returns `COMPLETED` without a second `birth_data` row, chart or message | FR-024 |
| 7 | No birth detail is stored while the state is `NEW`, `AWAITING_CONSENT` or `DECLINED` | FR-006 |
| 8 | When `selfHarm` is present, the reply carries the support line, via the output stage and not by restating it | FR-032a |
| 9 | At most **one** place-lookup call per `advance`, and none on a cache hit | FR-016d, §11 |
| 10 | `advance` writes at most one `onboarding_draft` row and updates at most one `app_user` row | §11 |

## What the caller must do first

`GuardedReplyHandler` owns the order (see [../data-model.md](../data-model.md)
"Order of operations"). Before calling `advance` it must have:

1. refused the message if the gate returned `REFUSED_HOSTILE` — injection,
   jailbreak or oversize (FR-032);
2. derived the self-harm signal from what the sender wrote, and passed it in
   (FR-032a).

It must **not** have consulted the topic gate's `OFF_TOPIC` / `UNMATCHED`
verdicts, which would refuse every onboarding answer (FR-033, research §4), and
must **not** have checked entitlement, which would turn the sender away before
they could be known (FR-034).

## Errors

| Condition | Behaviour |
|---|---|
| unparseable or invalid answer | a named re-ask; state unchanged. Not an exception |
| place lookup unreachable, timed out, or HTTP 402 | "could not look up, try shortly"; draft retained; recorded as a lookup failure, **distinct from no-match** (FR-016e, FR-020) |
| place name with no match | "give a nearby larger town"; state unchanged (FR-018) |
| selection not in `candidates_json` | re-offer the list (FR-017) |
| a non-text message | the existing `TEXT_ONLY` reply, except an interactive reply, which is a selection (FR-019) |
| any unexpected `RuntimeException` | logged; the user gets a fixed "something went wrong" rather than silence; the draft is not destroyed |
