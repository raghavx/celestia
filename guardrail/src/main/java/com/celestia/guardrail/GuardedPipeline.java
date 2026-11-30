package com.celestia.guardrail;

import com.celestia.core.toolkit.Sensitivity;
import java.util.Objects;

/**
 * The only type that calls an {@link Answerer}, and the reason Constitution V's
 * single route is structural rather than documentary (FR-003, FR-013).
 *
 * <p>An ArchUnit rule in {@code agent} forbids any class outside this one from
 * depending on a chat-model type, so there is no second path to write.
 *
 * <h2>What happens to a message</h2>
 *
 * <ol>
 *   <li>Normalise once, and derive the {@link SelfHarmSignal} — for <b>every</b>
 *       message, allowed or refused, because the support line is owed on what the
 *       sender wrote and not on what the gate decided (FR-015).
 *   <li>{@link Gate#decide}.
 *   <li>If <b>not</b> allowed: the answerer is <b>not called</b> — the property
 *       SC-001 measures — and the refusal still goes through the output stage, so
 *       no reply of any kind leaves this module without passing it (FR-013). A
 *       refused message carrying self-harm intent therefore still receives the
 *       support line.
 *   <li>If allowed: call the answerer exactly once, then decorate its draft.
 * </ol>
 */
public final class GuardedPipeline {

    private final Gate gate;
    private final OutputStage output;

    public GuardedPipeline(Gate gate, OutputStage output) {
        this.gate = Objects.requireNonNull(gate, "gate");
        this.output = Objects.requireNonNull(output, "output");
    }

    /** The shared pipeline over the bundled toolkit. */
    public static GuardedPipeline bundled() {
        return new GuardedPipeline(Gate.bundled(), OutputStage.bundled());
    }

    /**
     * Gate the message, answer it only if allowed, and decorate whatever comes
     * back.
     *
     * @return what to send the user — never null, never the raw draft
     */
    public OutputResult handle(GateRequest request, Answerer.AnswerContext context, Answerer answerer) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(answerer, "answerer");

        SelfHarmSignal selfHarm = selfHarm(request.text());

        GateDecision decision = gate.decide(request);
        if (!decision.isAllowed()) {
            // The answerer is never constructed, called or consulted here.
            return output.decorate(OutputRequest.refusal(selfHarm, context.recipientRef()));
        }

        Answerer.Answer answer = answerer.answer(request, context);
        Sensitivity sensitivityUsed = answer.sensitivityUsed();
        return output.decorate(new OutputRequest(
                answer.draft(), sensitivityUsed, selfHarm, context.recipientRef(), context.secrets()));
    }

    /** The decision alone, without answering — for callers that only need to gate. */
    public GateDecision gate(GateRequest request) {
        return gate.decide(request);
    }

    /**
     * The self-harm signal in a message, for a caller that replies on a path this
     * pipeline does not own (SPEC-017 FR-032a).
     *
     * <p><b>Why this is public.</b> Constitution V makes the support line
     * obligatory on a <em>reply</em>, and {@link #handle} already derives the
     * signal for every message, allowed or refused, "because the support line is
     * owed on what the sender wrote and not on what the gate decided". SPEC-017
     * adds a second reply path — a deterministic onboarding flow that invokes no
     * model and therefore cannot go through {@code handle}, whose topic gate would
     * refuse every onboarding answer ever typed. That path owes the same line, and
     * the only way it can discharge the obligation without a <em>second</em>
     * implementation of the derivation is for this one to be reachable.
     *
     * <p>{@code Normaliser} stays package-private: a caller gets the signal, not
     * the normalisation, so there remains exactly one place where NFKC folding and
     * invisible-character stripping happen. Two would drift, and the one that
     * drifted would be the one that missed a message.
     *
     * <p>The signal is taken from the normalised view truncated to the gate's
     * bound, so padding a message past 4,096 characters cannot drop the support
     * line.
     */
    public SelfHarmSignal selfHarm(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return SelfHarmSignal.NONE;
        }
        String forSignal = rawText.length() > Gate.MAX_MESSAGE_LENGTH
                ? rawText.substring(0, Gate.MAX_MESSAGE_LENGTH)
                : rawText;
        return SelfHarmSignal.of(Normaliser.normalise(forSignal).normalised());
    }
}
