package com.celestia.agent.onboarding.parse;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * "forget me" — a request to delete everything (Constitution VII).
 *
 * <p><b>Matched against the WHOLE message, never as a substring, and that is the
 * whole design.</b> A substring search would fire on
 * <em>"will my husband forget me?"</em> — a perfectly ordinary astrology question
 * — and irreversibly delete the chart of someone who was asking about their
 * marriage. Deleting on a false positive is far worse than missing a real request,
 * because a missed request can be repeated and a deletion cannot be undone.
 *
 * <p>So the message must be <em>essentially only</em> the request: the recognised
 * phrase, plus optional politeness and punctuation, and nothing else. Anything
 * longer is treated as not a request, and the user can simply say it on its own.
 *
 * <p>The flow then <b>confirms before deleting</b> — see
 * {@code OnboardingState.AWAITING_DELETE_CONFIRMATION}. Two controls on one
 * irreversible act is not redundancy.
 */
public final class ForgetRequestParser {

    /**
     * The whole message, after politeness is stripped. Anchored at both ends.
     *
     * <p>Deliberately narrow. "delete" alone is not enough — "delete my last
     * message" is not a deletion request for everything.
     */
    private static final Pattern WHOLE_MESSAGE = Pattern.compile(
            "^(?:"
                    + "forget me"
                    + "|forget (?:about )?(?:me|my data|my details|everything|all my data)"
                    + "|delete (?:me|my data|my details|my account|my chart|everything|all my data|all of my data)"
                    + "|remove (?:me|my data|my details|my account|everything|all my data)"
                    + "|erase (?:me|my data|my details|everything)"
                    + "|wipe (?:my data|my details|everything)"
                    + ")$");

    /** Stripped before matching, so "please forget me, thanks" still counts. */
    private static final Pattern POLITENESS = Pattern.compile(
            "\\b(please|pls|plz|kindly|thanks|thank you|thankyou|ok|okay|hi|hello|hey)\\b");

    public boolean isForgetRequest(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        // Strip punctuation and politeness, collapse whitespace. What is left must
        // be the request and nothing else.
        text = text.replaceAll("[.,!?;:\"']", " ");
        text = POLITENESS.matcher(text).replaceAll(" ");
        text = text.replaceAll("\\s+", " ").trim();
        return WHOLE_MESSAGE.matcher(text).matches();
    }
}
