package com.celestia.agent.onboarding.parse;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * "change my birth time" to <em>which field</em> (SPEC-017 T059, FR-025).
 *
 * <p>Pure, like its siblings. Deliberately narrow: it recognises an intent to
 * change one of the four collected fields and nothing else. An ambiguous request
 * ("change my details") returns {@link Parsed.Reason#AMBIGUOUS} so the flow asks
 * which field rather than guessing — changing the wrong field silently is the
 * same class of error as storing a misread date.
 */
public final class EditRequestParser {

    /** The four fields a user may correct. */
    public enum Field {
        NAME,
        BIRTH_DATE,
        BIRTH_TIME,
        BIRTH_PLACE
    }

    private static final Pattern INTENT =
            Pattern.compile("\\b(change|correct|update|fix|edit|wrong|mistake|amend)\\b");

    private static final Pattern NAME = Pattern.compile("\\bname\\b|\\bcall me\\b|\\bspell");

    private static final Pattern DATE = Pattern.compile("\\b(date|dob|birthday|day|year|month)\\b");

    private static final Pattern TIME = Pattern.compile("\\btime\\b|\\bhour\\b|\\bo'?clock\\b|\\bam\\b|\\bpm\\b");

    private static final Pattern PLACE =
            Pattern.compile("\\b(place|city|town|village|birthplace|location|where)\\b");

    /**
     * Whether this message is asking to change something at all.
     *
     * <p>Separate from {@link #parse} because the flow needs to know, while the
     * user is {@code ONBOARDED}, whether a message is an edit request or just a
     * message — and most messages are not.
     */
    public boolean looksLikeEditRequest(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String text = raw.toLowerCase(Locale.ROOT);
        return INTENT.matcher(text).find()
                && (NAME.matcher(text).find()
                        || DATE.matcher(text).find()
                        || TIME.matcher(text).find()
                        || PLACE.matcher(text).find());
    }

    /** Which field, or a reason the flow must ask. */
    public Parsed<Field> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Parsed.ask(Parsed.Reason.BLANK);
        }
        String text = raw.toLowerCase(Locale.ROOT);

        // Time before date: "birth time" contains neither "date" nor "day", but
        // "change my time of birth" must not fall through to the date branch.
        boolean time = TIME.matcher(text).find();
        boolean date = DATE.matcher(text).find();
        boolean name = NAME.matcher(text).find();
        boolean place = PLACE.matcher(text).find();

        int matches = (time ? 1 : 0) + (date ? 1 : 0) + (name ? 1 : 0) + (place ? 1 : 0);
        if (matches == 0) {
            return Parsed.ask(Parsed.Reason.UNPARSEABLE);
        }
        if (matches > 1) {
            // Two fields named at once — ask, rather than pick the first.
            return Parsed.ask(Parsed.Reason.AMBIGUOUS);
        }
        if (time) {
            return Parsed.of(Field.BIRTH_TIME);
        }
        if (date) {
            return Parsed.of(Field.BIRTH_DATE);
        }
        if (place) {
            return Parsed.of(Field.BIRTH_PLACE);
        }
        return Parsed.of(Field.NAME);
    }
}
