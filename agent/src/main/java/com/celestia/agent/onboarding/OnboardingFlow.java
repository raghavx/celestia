package com.celestia.agent.onboarding;

import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.guardrail.SelfHarmSignal;

/**
 * Onboarding, as the reply path sees it (SPEC-017,
 * contracts/onboarding-fsm.md). The one entry point.
 *
 * <p><b>The ten guarantees in that contract are what the tests assert.</b> Four
 * are worth repeating here because they are the ones a change could quietly break:
 *
 * <ul>
 *   <li><b>No chat model is invoked</b>, directly or transitively (FR-031,
 *       FR-033). Enforced by an ArchUnit rule on this package, not by review.
 *   <li><b>No turn permit is taken</b> and nothing blocks on one (FR-035), so a
 *       stranger mid-onboarding cannot lock the owner out of a reading.
 *   <li><b>No chart is computed</b> unless the step returns
 *       {@link OnboardingStep.Completion#COMPLETED} (FR-036).
 *   <li><b>A failed parse or validation leaves the state where it was</b>
 *       (FR-012). {@code advance} never throws for bad input; a re-ask is a value.
 * </ul>
 *
 * <p><b>What the caller must do first</b> ({@code GuardedReplyHandler} owns the
 * order): refuse the message if the gate returned {@code REFUSED_HOSTILE}, which
 * covers injection, jailbreak and oversize (FR-032); and derive the self-harm
 * signal from what the sender wrote and pass it in (FR-032a). It must <b>not</b>
 * have consulted the topic gate's {@code OFF_TOPIC} or {@code UNMATCHED} verdicts,
 * which would refuse every onboarding answer ever typed, and must <b>not</b> have
 * checked entitlement, which would turn the sender away before they could be known
 * (FR-034).
 */
public interface OnboardingFlow {

    /**
     * Advances the flow by one message and returns what to send.
     *
     * <p>Never null, and never throws for bad input: an unparseable answer is a
     * re-ask, not an exception.
     *
     * @param user the sender
     * @param input the message — text to parse, or a row they tapped
     * @param selfHarm what the sender's own words carried, derived by the caller.
     *     When present the reply must carry the support line (FR-032a)
     */
    OnboardingStep advance(AppUserRef user, OnboardingInput input, SelfHarmSignal selfHarm);

    /**
     * Whether this message belongs to the flow rather than to the answering path.
     *
     * <p><b>It takes the message, not only the user</b>, because a correction
     * arrives from an already-onboarded person: "change my birth time" is
     * onboarding's to handle, while "when will I get married?" from the same user
     * is not (FR-025). Deciding that without reading the message would mean either
     * swallowing every message an onboarded user sends, or never reaching a
     * correction at all.
     */
    boolean applies(AppUserRef user, OnboardingInput input);
}
