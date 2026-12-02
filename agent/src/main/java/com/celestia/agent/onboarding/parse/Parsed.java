package com.celestia.agent.onboarding.parse;

import java.util.List;
import java.util.Optional;

/**
 * A validated value, or a named reason to ask again (SPEC-017 T013, FR-012).
 *
 * <p><b>Never an exception.</b> An answer that cannot be understood is the normal
 * case in a conversation, not an error condition, and modelling it as a value is
 * what makes "the state does not advance" the default rather than something each
 * branch of the flow has to remember.
 *
 * <p>An {@link Ask} carries a {@link Reason} rather than a sentence, because the
 * wording belongs to {@code OnboardingMessages} and this package is pure. Where a
 * reason needs data to be useful — the two readings of an ambiguous date — it
 * travels in {@link Ask#options()}.
 *
 * @param <T> the typed value this parser produces
 */
public sealed interface Parsed<T> {

    /** Why the flow must ask again. The flow maps these to the product's wording. */
    enum Reason {
        /** Nothing was said. */
        BLANK,
        /** Said, but not recognisable as this kind of answer. */
        UNPARSEABLE,
        /** Recognisable, but with more than one reasonable reading (FR-013). */
        AMBIGUOUS,
        /** Understood, but outside what could be true — a future birth date (FR-011). */
        OUT_OF_RANGE
    }

    /** Understood and within range. */
    record Value<T>(T value) implements Parsed<T> {
        public Value {
            java.util.Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Not understood, or understood two ways.
     *
     * @param reason which of the four cases this is
     * @param options the readings to offer, when {@link Reason#AMBIGUOUS}; empty
     *     otherwise
     */
    record Ask<T>(Reason reason, List<String> options) implements Parsed<T> {
        public Ask {
            java.util.Objects.requireNonNull(reason, "reason");
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    static <T> Parsed<T> of(T value) {
        return new Value<>(value);
    }

    static <T> Parsed<T> ask(Reason reason) {
        return new Ask<>(reason, List.of());
    }

    static <T> Parsed<T> ambiguous(List<String> options) {
        return new Ask<>(Reason.AMBIGUOUS, options);
    }

    /**
     * The value, when there is one.
     *
     * <p>Named {@code asOptional} rather than {@code value} because
     * {@link Value}'s record component already owns that name.
     */
    default Optional<T> asOptional() {
        return this instanceof Value<T>(T v) ? Optional.of(v) : Optional.empty();
    }

    default boolean understood() {
        return this instanceof Value<T>;
    }
}
