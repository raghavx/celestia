package com.celestia.agent.onboarding.parse;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Yes, no, or neither (SPEC-017 T017) — used for consent (FR-005) and for the
 * confirmation step (FR-021).
 *
 * <p><b>Neither is the important case.</b> Confirmation must be an explicit answer
 * and is never inferred from silence or from whatever the next message happens to
 * be, so a message that is not a yes and not a no returns
 * {@link Parsed.Reason#UNPARSEABLE} and the state does not move. A flow that read
 * "ok what about my career" as consent would have taken permission nobody gave.
 */
public final class YesNoParser {

    private static final Pattern YES = Pattern.compile(
            "^(y|ya|yes|yeah|yep|yup|ok|okay|sure|correct|right|confirm|confirmed|agreed|agree|fine|go ahead|proceed|haan|han|ji|theek|thik)$");

    private static final Pattern NO = Pattern.compile(
            "^(n|no|nope|nah|wrong|incorrect|not correct|cancel|stop|decline|disagree|nahi|nahin)$");

    /** What the user said. */
    public enum YesNo {
        YES,
        NO
    }

    public Parsed<YesNo> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Parsed.ask(Parsed.Reason.BLANK);
        }
        String text = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[.!]+$", "").replaceAll("\\s+", " ");
        if (YES.matcher(text).matches()) {
            return Parsed.of(YesNo.YES);
        }
        if (NO.matcher(text).matches()) {
            return Parsed.of(YesNo.NO);
        }
        return Parsed.ask(Parsed.Reason.UNPARSEABLE);
    }
}
