package com.celestia.agent.onboarding.parse;

/**
 * A name, trimmed and bounded (SPEC-017, FR-011's validation table).
 *
 * <p>Deliberately permissive about <em>content</em> and strict only about shape.
 * Names carry apostrophes, hyphens, spaces, initials and scripts this product has
 * no business judging; the only things refused are nothing at all and more than
 * the column holds.
 */
public final class NameParser {

    /** Matches {@code birth_data.name} and {@code onboarding_draft.name}. */
    public static final int MAX_LENGTH = 120;

    public Parsed<String> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Parsed.ask(Parsed.Reason.BLANK);
        }
        String name = raw.trim().replaceAll("\\s+", " ");
        if (name.length() > MAX_LENGTH) {
            return Parsed.ask(Parsed.Reason.OUT_OF_RANGE);
        }
        return Parsed.of(name);
    }
}
