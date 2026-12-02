package com.celestia.agent.onboarding.parse;

import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "around 4 in the morning" to a {@link LocalTime}, or to <em>unknown</em>
 * (SPEC-017 T016, research §6's time rows).
 *
 * <p><b>An unknown birth time is a first-class answer, not a failure</b> (FR-014).
 * Many people genuinely do not know it; a product that refuses to proceed without
 * one excludes them, and one that guesses produces a chart whose cusps are
 * fiction. {@link Answer#unknown()} is how the flow records the difference.
 *
 * <p><b>Midnight is ambiguous and is asked about.</b> "12am" and "midnight" could
 * begin or end the stated day, and in a chart that is a different day — so the
 * difference is real and the user is asked rather than a convention applied
 * (FR-013).
 */
public final class BirthTimeParser {

    /** The answer: a time, or an explicit "I don't know". */
    public record Answer(Optional<LocalTime> time) {

        public Answer {
            java.util.Objects.requireNonNull(time, "time");
        }

        public static Answer at(LocalTime t) {
            return new Answer(Optional.of(t));
        }

        /** The user said they do not know. Recorded as unknown, never guessed. */
        public static Answer unknown() {
            return new Answer(Optional.empty());
        }

        public boolean isKnown() {
            return time.isPresent();
        }
    }

    private static final Pattern DONT_KNOW = Pattern.compile(
            "\\b(dont|don't|do not|doesnt|doesn't)\\s+(know|remember)\\b"
                    + "|\\bno\\s+(idea|clue)\\b"
                    + "|\\bnot\\s+(sure|known)\\b"
                    + "|\\bunknown\\b"
                    + "|\\bno\\s+time\\b"
                    + "|^(dunno|unsure|skip)$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MIDNIGHT = Pattern.compile("\\bmidnight\\b|\\b12\\s*(am|a\\.m\\.)\\b");

    private static final Pattern NOON = Pattern.compile("\\bnoon\\b|\\bmidday\\b|\\b12\\s*(pm|p\\.m\\.)\\b");

    /** {@code 4}, {@code 4:30}, {@code 04.30}, optionally followed by am/pm. */
    private static final Pattern CLOCK =
            Pattern.compile("(?<h>\\d{1,2})\\s*(?:[:.]\\s*(?<m>\\d{2}))?\\s*(?<ap>am|pm|a\\.m\\.|p\\.m\\.)?");

    private static final Pattern MORNING = Pattern.compile("\\b(morning|dawn|sunrise|early)\\b");

    private static final Pattern AFTERNOON = Pattern.compile("\\b(afternoon|noon)\\b");

    private static final Pattern EVENING = Pattern.compile("\\b(evening|night|dusk|sunset|late)\\b");

    public Parsed<Answer> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Parsed.ask(Parsed.Reason.BLANK);
        }
        String text = raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");

        if (DONT_KNOW.matcher(text).find()) {
            return Parsed.of(Answer.unknown());
        }
        if (MIDNIGHT.matcher(text).find()) {
            // Two real readings, a day apart in the chart. Ask.
            return Parsed.ambiguous(List.of("00:00 — the start of that day", "00:00 — the start of the next day"));
        }
        if (NOON.matcher(text).find()) {
            return Parsed.of(Answer.at(LocalTime.NOON));
        }

        Matcher clock = CLOCK.matcher(text);
        if (!clock.find()) {
            return Parsed.ask(Parsed.Reason.UNPARSEABLE);
        }
        int hour = Integer.parseInt(clock.group("h"));
        int minute = clock.group("m") == null ? 0 : Integer.parseInt(clock.group("m"));
        if (hour > 23 || minute > 59) {
            return Parsed.ask(Parsed.Reason.OUT_OF_RANGE);
        }

        String meridiem = clock.group("ap");
        if (meridiem != null) {
            return Parsed.of(Answer.at(LocalTime.of(to24(hour, meridiem.startsWith("p")), minute)));
        }
        if (hour > 12) {
            // Already unambiguous on a 24-hour reading.
            return Parsed.of(Answer.at(LocalTime.of(hour, minute)));
        }
        if (clock.group("m") != null) {
            // An explicit separator with minutes — "04:00", "7.45" — is 24-hour
            // notation by convention, and reading it any other way would make
            // "00:30" mean half past midday. A bare hour is the ambiguous case,
            // and it is handled below.
            return Parsed.of(Answer.at(LocalTime.of(hour, minute)));
        }
        // A bare 1..12 needs a part of the day, from the words around it.
        if (MORNING.matcher(text).find()) {
            return Parsed.of(Answer.at(LocalTime.of(hour == 12 ? 0 : hour, minute)));
        }
        if (AFTERNOON.matcher(text).find() || EVENING.matcher(text).find()) {
            return Parsed.of(Answer.at(LocalTime.of(to24(hour, true), minute)));
        }
        // "4" alone is 04:00 or 16:00 — a real ambiguity, so ask (FR-013).
        return Parsed.ambiguous(List.of(
                render(LocalTime.of(hour == 12 ? 0 : hour, minute)),
                render(LocalTime.of(to24(hour, true), minute))));
    }

    private static int to24(int hour, boolean pm) {
        if (pm) {
            return hour == 12 ? 12 : hour + 12;
        }
        return hour == 12 ? 0 : hour;
    }

    private static String render(LocalTime t) {
        return String.format(Locale.ENGLISH, "%02d:%02d", t.getHour(), t.getMinute());
    }
}
