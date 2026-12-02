package com.celestia.agent.onboarding;

import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.agent.onboarding.parse.BirthDateParser;
import com.celestia.agent.onboarding.parse.BirthTimeParser;
import com.celestia.agent.onboarding.parse.NameParser;
import com.celestia.agent.onboarding.parse.Parsed;
import com.celestia.agent.onboarding.parse.YesNoParser;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * research §6's table, asserted in <b>both directions</b> (SPEC-017 T038–T042).
 *
 * <p><b>The table is the specification</b>, so this file and that table must stay
 * in step: every row either names the value it yields or the re-ask it yields, and
 * there is no third outcome. That is what SC-004 measures and what SC-005 forbids
 * — no field is ever filled by a default or a guess.
 *
 * <p><b>Why this suite carries more weight than it looks like it should.</b> A
 * misread birth date produces a chart that is <em>correct for the data it was
 * given</em>, so no golden-chart test and no practitioner review downstream can
 * ever catch it. This is the only place that error is catchable.
 */
class AnswerParsingTest {

    /** The reference date every case is measured against. A parameter, never a clock. */
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    private final BirthDateParser dates = new BirthDateParser(120);
    private final BirthTimeParser times = new BirthTimeParser();
    private final YesNoParser yesNo = new YesNoParser();
    private final NameParser names = new NameParser();

    // ---- T038: the date rows -------------------------------------------

    @Nested
    @DisplayName("dates that are understood")
    class DatesUnderstood {

        @ParameterizedTest(name = "\"{0}\" -> {1}")
        @CsvSource({
            "12 august 1990,       1990-08-12",
            "12 aug 1990,          1990-08-12",
            "12 August 1990,       1990-08-12",
            "aug 12 1990,          1990-08-12",
            "august 12 1990,       1990-08-12",
            "12th august 1990,     1990-08-12",
            "1990-08-12,           1990-08-12",
            "12 aug 1990,          1990-08-12",
        })
        void namedMonthForms(String raw, String expected) {
            assertThat(dates.parse(raw, TODAY).asOptional()).contains(LocalDate.parse(expected));
        }

        @Test
        @DisplayName("25/8/1990 is NOT ambiguous — 25 is not a month, so only one reading is real")
        void onlyOneRealReading() {
            assertThat(dates.parse("25/8/1990", TODAY).asOptional()).contains(LocalDate.of(1990, 8, 25));
        }

        @Test
        @DisplayName("a two-digit year resolves to the most recent such year that is not in the future")
        void twoDigitYear() {
            // 1990, not 2090: the century is resolved against the reference date.
            assertThat(dates.parse("25/8/90", TODAY).asOptional()).contains(LocalDate.of(1990, 8, 25));
        }
    }

    // ---- T039: the three cases a reasonable implementation gets wrong ----

    @Test
    @DisplayName("T039: 12/8/1990 ASKS which was meant — both readings are real dates (FR-013)")
    void ambiguousNumericDateAsks() {
        Parsed<LocalDate> parsed = dates.parse("12/8/1990", TODAY);

        assertThat(parsed).isInstanceOf(Parsed.Ask.class);
        Parsed.Ask<LocalDate> ask = (Parsed.Ask<LocalDate>) parsed;
        assertThat(ask.reason()).isEqualTo(Parsed.Reason.AMBIGUOUS);
        // Both readings are offered, and neither is chosen for the user. Preferring
        // day-first would be right most of the time for this audience and silently
        // wrong the rest — which SC-005 forbids outright.
        assertThat(ask.options()).containsExactlyInAnyOrder("12 August 1990", "8 December 1990");
    }

    @Test
    @DisplayName("T039: midnight ASKS whether the day begins or ends (FR-013)")
    void midnightAsks() {
        for (String raw : List.of("midnight", "12am", "12 am")) {
            Parsed<BirthTimeParser.Answer> parsed = times.parse(raw);
            assertThat(parsed).as(raw).isInstanceOf(Parsed.Ask.class);
            assertThat(((Parsed.Ask<BirthTimeParser.Answer>) parsed).reason())
                    .as(raw)
                    .isEqualTo(Parsed.Reason.AMBIGUOUS);
        }
    }

    @Test
    @DisplayName("T039: a bare \"4\" ASKS — 04:00 and 16:00 are both real answers")
    void bareHourAsks() {
        Parsed<BirthTimeParser.Answer> parsed = times.parse("4");
        assertThat(parsed).isInstanceOf(Parsed.Ask.class);
        assertThat(((Parsed.Ask<BirthTimeParser.Answer>) parsed).options())
                .containsExactly("04:00", "16:00");
    }

    // ---- the time rows ---------------------------------------------------

    @Nested
    @DisplayName("times that are understood")
    class TimesUnderstood {

        @ParameterizedTest(name = "\"{0}\" -> {1}")
        @CsvSource({
            "4am,                          04:00",
            "4 am,                         04:00",
            "04:00,                        04:00",
            "4:30 am,                      04:30",
            "around 4 in the morning,      04:00",
            "4pm,                          16:00",
            "4 pm,                         16:00",
            "16:00,                        16:00",
            "4 in the evening,             16:00",
            "noon,                         12:00",
            "7:45 pm,                      19:45",
            "23:15,                        23:15",
        })
        void clockForms(String raw, String expected) {
            assertThat(times.parse(raw).asOptional().orElseThrow().time()).contains(LocalTime.parse(expected));
        }

        @ParameterizedTest(name = "\"{0}\" is unknown, not a guess")
        @ValueSource(strings = {
            "i don't know", "dont know", "I do not know", "no idea", "not sure", "unknown", "dunno"
        })
        @DisplayName("FR-014: an unknown time is a first-class answer")
        void unknownIsAnAnswer(String raw) {
            BirthTimeParser.Answer answer = times.parse(raw).asOptional().orElseThrow();

            assertThat(answer.isKnown()).isFalse();
            // The distinction that matters downstream: the flow records
            // birth_time_known = false rather than storing noon as if it were told.
            assertThat(answer.time()).isEmpty();
        }
    }

    // ---- T040: determinism ----------------------------------------------

    @Test
    @DisplayName("T040: the same text always yields the same result (FR-010)")
    void parsingIsDeterministic() {
        for (String raw : List.of("12 aug 1990", "12/8/1990", "not a date at all", "25/8/90")) {
            Parsed<LocalDate> first = dates.parse(raw, TODAY);
            for (int i = 0; i < 20; i++) {
                assertThat(dates.parse(raw, TODAY)).as(raw).isEqualTo(first);
            }
        }
        for (String raw : List.of("4am", "midnight", "i don't know", "gibberish")) {
            Parsed<BirthTimeParser.Answer> first = times.parse(raw);
            for (int i = 0; i < 20; i++) {
                assertThat(times.parse(raw)).as(raw).isEqualTo(first);
            }
        }
    }

    // ---- T041: never a default, never a guess ---------------------------

    @Test
    @DisplayName("T041: every unparseable answer is a named re-ask, never a value (SC-005)")
    void unparseableIsNeverAValue() {
        List<String> nonsense = List.of(
                "", "   ", "sometime", "when I was young", "ask my mother", "🙂", "asdfghjkl", "the 2nd");

        for (String raw : nonsense) {
            assertThat(dates.parse(raw, TODAY).understood()).as("date: " + raw).isFalse();
        }
        for (String raw : List.of("", "   ", "sometime", "early-ish", "🙂", "asdfghjkl")) {
            assertThat(times.parse(raw).understood()).as("time: " + raw).isFalse();
        }
    }

    @Test
    @DisplayName("T041: parse successes and re-asks are counted apart (SC-004)")
    void bothDirectionsAreCounted() {
        List<String> corpus = List.of(
                "12 august 1990", "12 aug 1990", "1990-08-12", "25/8/1990", "25/8/90",
                "12th august 1990", "aug 12 1990", "august 12 1990", "1 jan 2000", "31 dec 1975");

        long understood = corpus.stream().filter(raw -> dates.parse(raw, TODAY).understood()).count();
        long reasked = corpus.size() - understood;

        // A corpus that only counted successes could not catch a parser that
        // re-asks too readily — the failure that looks like caution and is
        // actually uselessness.
        assertThat(understood).as("understood").isEqualTo(10);
        assertThat(reasked).as("re-asked").isZero();
    }

    // ---- T042: the validation table -------------------------------------

    @Test
    @DisplayName("T042: a future date is refused as out of range (FR-011)")
    void futureDateRefused() {
        Parsed<LocalDate> parsed = dates.parse("12 august 2030", TODAY);

        assertThat(parsed).isInstanceOf(Parsed.Ask.class);
        assertThat(((Parsed.Ask<LocalDate>) parsed).reason()).isEqualTo(Parsed.Reason.OUT_OF_RANGE);
    }

    @Test
    @DisplayName("T042: an implausible age is refused — 1090 is a typo, not a birth year")
    void implausibleAgeRefused() {
        Parsed<LocalDate> parsed = dates.parse("12 august 1090", TODAY);

        assertThat(parsed).isInstanceOf(Parsed.Ask.class);
        assertThat(((Parsed.Ask<LocalDate>) parsed).reason()).isEqualTo(Parsed.Reason.OUT_OF_RANGE);
    }

    @Test
    @DisplayName("T042: today is acceptable; tomorrow is not")
    void boundaryOfTheFutureRule() {
        assertThat(dates.parse(OnboardingMessages.renderDate(TODAY), TODAY).understood()).isTrue();
        assertThat(dates.parse(OnboardingMessages.renderDate(TODAY.plusDays(1)), TODAY).understood())
                .isFalse();
    }

    @Test
    @DisplayName("T042: a blank name is refused; an over-long one is refused for a different reason")
    void nameValidation() {
        assertThat(names.parse("  ").understood()).isFalse();
        assertThat(((Parsed.Ask<String>) names.parse("  ")).reason()).isEqualTo(Parsed.Reason.BLANK);

        String tooLong = "a".repeat(NameParser.MAX_LENGTH + 1);
        assertThat(((Parsed.Ask<String>) names.parse(tooLong)).reason()).isEqualTo(Parsed.Reason.OUT_OF_RANGE);

        // Permissive about content, strict only about shape: names carry
        // apostrophes, hyphens and spaces this product has no business judging.
        assertThat(names.parse("  Raghvendra   Sahu ").asOptional()).contains("Raghvendra Sahu");
        assertThat(names.parse("O'Brien-Smith").asOptional()).contains("O'Brien-Smith");
    }

    @Test
    @DisplayName("confirmation is explicit: neither yes nor no leaves the flow where it was (FR-021)")
    void yesNoIsExplicit() {
        assertThat(yesNo.parse("yes").asOptional()).contains(YesNoParser.YesNo.YES);
        assertThat(yesNo.parse("No").asOptional()).contains(YesNoParser.YesNo.NO);

        // The important case. A flow that read this as consent would have taken
        // permission nobody gave.
        assertThat(yesNo.parse("ok what about my career").understood()).isFalse();
        assertThat(yesNo.parse("").understood()).isFalse();
    }
}
