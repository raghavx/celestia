package com.celestia.agent.onboarding.parse;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "12 aug 1990" to a {@link LocalDate} (SPEC-017 T015, research §6's date rows).
 *
 * <p><b>Pure.</b> The reference date — today, as far as the caller is concerned —
 * is a parameter, so "not in the future" is testable without freezing a clock.
 *
 * <p><b>The ambiguity rule is the load-bearing part of this class.</b> A numeric
 * date with two valid readings returns {@link Parsed.Reason#AMBIGUOUS} carrying
 * both, and the flow asks. Preferring day-first would be right most of the time
 * for this audience and silently wrong the rest — and a wrong birth date produces
 * a chart that is correct for the data it was given, so nothing downstream can
 * catch it. SC-005 forbids that trade outright.
 */
public final class BirthDateParser {

    /** Named-month forms, tried in order. Case-insensitive; day-first and month-first both read the same. */
    private static final List<DateTimeFormatter> NAMED = List.of(
            pattern("d MMMM uuuu"),
            pattern("d MMM uuuu"),
            pattern("MMMM d uuuu"),
            pattern("MMM d uuuu"),
            pattern("uuuu-MM-dd"));

    /** Three numbers with a separator: the only shape that can be ambiguous. */
    private static final Pattern NUMERIC =
            Pattern.compile("^(\\d{1,4})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,4})$");

    /** Ordinal suffixes and filler the named forms do not expect. */
    private static final Pattern NOISE =
            Pattern.compile("\\b(\\d{1,2})(st|nd|rd|th)\\b", Pattern.CASE_INSENSITIVE);

    private static final int TWO_DIGIT_PIVOT_SLACK = 0;

    private final int maxAgeYears;

    public BirthDateParser(int maxAgeYears) {
        if (maxAgeYears <= 0) {
            throw new IllegalArgumentException("maxAgeYears must be positive, got " + maxAgeYears);
        }
        this.maxAgeYears = maxAgeYears;
    }

    /**
     * Reads a date, or says why it cannot.
     *
     * @param raw what the user typed
     * @param today the reference date: what "in the future" and "too long ago"
     *     are measured against. A parameter, not a clock read
     */
    public Parsed<LocalDate> parse(String raw, LocalDate today) {
        if (raw == null || raw.isBlank()) {
            return Parsed.ask(Parsed.Reason.BLANK);
        }
        String text = normalise(raw);

        LocalDate named = tryNamed(text);
        if (named != null) {
            return inRange(named, today);
        }

        Matcher numeric = NUMERIC.matcher(text);
        if (numeric.matches()) {
            return fromNumeric(numeric, today);
        }
        return Parsed.ask(Parsed.Reason.UNPARSEABLE);
    }

    /**
     * Both readings of three numbers, deduplicated. An ISO-looking first field
     * (four digits) is unambiguous; otherwise day-first and month-first are both
     * tried and the caller is asked when both are real dates.
     */
    private Parsed<LocalDate> fromNumeric(Matcher m, LocalDate today) {
        int a = Integer.parseInt(m.group(1));
        int b = Integer.parseInt(m.group(2));
        int c = Integer.parseInt(m.group(3));

        List<LocalDate> readings = new ArrayList<>();
        if (m.group(1).length() == 4) {
            // uuuu-MM-dd: no other reading is plausible.
            addIfReal(readings, a, b, c);
        } else {
            int year = resolveYear(c, today);
            addIfReal(readings, year, b, a); // day first  (a = day,   b = month)
            addIfReal(readings, year, a, b); // month first(a = month, b = day)
        }

        List<LocalDate> distinct = readings.stream().distinct().toList();
        if (distinct.isEmpty()) {
            return Parsed.ask(Parsed.Reason.UNPARSEABLE);
        }
        if (distinct.size() == 1) {
            return inRange(distinct.getFirst(), today);
        }
        // Two real dates. Offer only those that could actually be a birth date,
        // so "13/12/2030" asks about range rather than about which reading.
        List<LocalDate> plausible =
                distinct.stream().filter(d -> inRange(d, today).understood()).toList();
        if (plausible.isEmpty()) {
            return inRange(distinct.getFirst(), today);
        }
        if (plausible.size() == 1) {
            return Parsed.of(plausible.getFirst());
        }
        return Parsed.ambiguous(plausible.stream().map(BirthDateParser::render).toList());
    }

    private static void addIfReal(List<LocalDate> into, int year, int month, int day) {
        try {
            into.add(LocalDate.of(year, month, day));
        } catch (DateTimeException notARealDate) {
            // Not a reading at all — 25 is not a month. Silently skipped, which is
            // exactly what disambiguates "25/8/1990".
        }
    }

    /**
     * A two-digit year, resolved against the reference date: the most recent such
     * year that is not in the future. "90" in 2026 is 1990, not 2090.
     */
    private static int resolveYear(int raw, LocalDate today) {
        if (raw > 99) {
            return raw;
        }
        int century = today.getYear() / 100 * 100;
        int candidate = century + raw;
        return candidate > today.getYear() + TWO_DIGIT_PIVOT_SLACK ? candidate - 100 : candidate;
    }

    /** FR-011: a real date is not yet an acceptable one. */
    private Parsed<LocalDate> inRange(LocalDate date, LocalDate today) {
        if (date.isAfter(today)) {
            return Parsed.ask(Parsed.Reason.OUT_OF_RANGE);
        }
        if (date.isBefore(today.minusYears(maxAgeYears))) {
            return Parsed.ask(Parsed.Reason.OUT_OF_RANGE);
        }
        return Parsed.of(date);
    }

    private static LocalDate tryNamed(String text) {
        for (DateTimeFormatter f : NAMED) {
            try {
                return LocalDate.parse(text, f);
            } catch (DateTimeParseException notThisShape) {
                // Try the next shape. Exhausting them all is a legitimate outcome,
                // not a failure: the numeric forms are tried next.
            }
        }
        return null;
    }

    /** Collapses whitespace, drops commas and ordinal suffixes, lower-cases. */
    private static String normalise(String raw) {
        String text = raw.trim().toLowerCase(Locale.ROOT).replace(",", " ");
        text = NOISE.matcher(text).replaceAll("$1");
        return text.replaceAll("\\s+", " ").trim();
    }

    /** How a reading is shown back when asking which was meant. */
    private static String render(LocalDate d) {
        return d.getDayOfMonth() + " "
                + d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " "
                + d.getYear();
    }

    /**
     * A case-insensitive formatter.
     *
     * <p>{@code ofPattern} alone is <b>case-sensitive</b> for month names, so
     * "august" would not match {@code MMMM} while "August" would — and this class
     * lower-cases its input before parsing, which would have made every named-month
     * form fail. Found by T038 rather than by reading the code.
     */
    private static DateTimeFormatter pattern(String p) {
        return new DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(p)
                .toFormatter(Locale.ENGLISH);
    }
}
