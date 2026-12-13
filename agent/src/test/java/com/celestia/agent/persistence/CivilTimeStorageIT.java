package com.celestia.agent.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.StoredBirth;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.ResolvedBirth;
import com.celestia.geo.place.PlaceCandidate;
import com.celestia.geo.time.TimeshapeTimeZoneResolver;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code birth_data} stores the <b>civil</b> birth time, not an instant in
 * disguise (SPEC-007 FR-012).
 *
 * <p><b>Why this asserts the raw column and not a round-trip.</b> A round-trip is
 * self-consistent under any conversion — write 18:35, Hibernate shifts it to
 * 13:05, read it back, Hibernate shifts it home, and the test passes while the
 * stored row is wrong. That is exactly how this defect survived: it was found by
 * querying the database by hand, after a chart was cast through the console.
 *
 * <p><b>What was wrong.</b> {@code hibernate.jdbc.time_zone=UTC} is load-bearing
 * for {@code birth_utc}, an {@code Instant} in a {@code DATETIME} column that has
 * no zone of its own (and cannot be {@code TIMESTAMP}, whose range starts in
 * 1970, because births predate it). The same setting was also being applied to
 * {@code birth_time}, a {@code LocalTime} with no instant in it at all — so a
 * birth at 18:35 in Asia/Kolkata was stored as 13:05.
 *
 * <p><b>Why it mattered even though nothing was visibly broken.</b> The chart is
 * computed from {@code birth_utc} and was always right. But the row contradicted
 * itself — 13:05 civil plus the recorded {@code +05:30} offset is 07:35 UTC, not
 * the 13:05 UTC in {@code birth_utc} — and the civil value's meaning depended on
 * the JVM's zone, so writing in one zone and reading in another silently moves
 * every birth time.
 */
class CivilTimeStorageIT extends PersistenceIT {

    /** 18:35 in Asia/Kolkata: +05:30, so a UTC shift would show as 13:05. */
    private static final LocalDate BIRTH_DATE = LocalDate.of(1982, 4, 2);

    private static final LocalTime BIRTH_TIME = LocalTime.of(18, 35);

    private static final PlaceCandidate GHAZIPUR =
            new PlaceCandidate("test:ghazipur", "Ghazipur", "India", "Uttar Pradesh", 25.58, 83.58, "test");

    @Autowired
    private UserAccountService accounts;

    @Autowired
    private BirthDataStore births;

    @Autowired
    private DataSource dataSource;

    private long seed() {
        long userId = accounts.findOrCreate("+9199000" + (System.nanoTime() % 100000)).id();
        ResolvedBirth resolved = new BirthMomentResolver(new TimeshapeTimeZoneResolver())
                .resolve(GHAZIPUR, BIRTH_DATE, BIRTH_TIME, null);
        births.save(userId, "Civil Time", "Ghazipur", resolved);
        return userId;
    }

    @Test
    @DisplayName("the RAW birth_time column holds the civil time, not a UTC shift of it")
    void rawColumnIsTheCivilTime() {
        long userId = seed();

        // CAST to CHAR so the value is read as text: no driver, calendar or
        // Hibernate conversion can launder it on the way out.
        String stored = new JdbcTemplate(dataSource).queryForObject(
                "SELECT CAST(birth_time AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);

        assertThat(stored).isEqualTo("18:35:00");
    }

    @Test
    @DisplayName("the raw birth_date column holds the civil date")
    void rawDateIsTheCivilDate() {
        long userId = seed();

        String stored = new JdbcTemplate(dataSource).queryForObject(
                "SELECT CAST(birth_date AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);

        assertThat(stored).isEqualTo("1982-04-02");
    }

    @Test
    @DisplayName("birth_utc remains a real UTC instant — the setting it needs is untouched")
    void birthUtcIsStillUtc() {
        long userId = seed();

        String stored = new JdbcTemplate(dataSource).queryForObject(
                "SELECT CAST(birth_utc AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);

        // 18:35 IST is 13:05 UTC. This column is SUPPOSED to be shifted.
        assertThat(stored).isEqualTo("1982-04-02 13:05:00");
    }

    @Test
    @DisplayName("the three columns agree arithmetically: civil - offset == birth_utc")
    void theRowIsSelfConsistent() {
        long userId = seed();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        String civilDate = jdbc.queryForObject(
                "SELECT CAST(birth_date AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);
        String civilTime = jdbc.queryForObject(
                "SELECT CAST(birth_time AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);
        String utc = jdbc.queryForObject(
                "SELECT CAST(birth_utc AS CHAR) FROM birth_data WHERE user_id = ?", String.class, userId);
        String offset = jdbc.queryForObject(
                "SELECT offset_applied FROM birth_data WHERE user_id = ?", String.class, userId);

        // This is the assertion the defect failed: a row whose own columns
        // disagree is wrong whatever any round-trip says.
        //
        // Compared as values, not as text: LocalDateTime.toString() omits ":00"
        // seconds while MySQL always renders them, so a string comparison fails on
        // formatting and says nothing about correctness.
        var derived = LocalDate.parse(civilDate)
                .atTime(LocalTime.parse(civilTime))
                .atOffset(ZoneOffset.of(offset))
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        assertThat(derived).isEqualTo(java.time.LocalDateTime.parse(utc.replace(' ', 'T')));
    }

    @Test
    @DisplayName("an unknown birth time stays NULL — the converter must not invent a civil time")
    void unknownTimeStaysNull() {
        long userId = accounts.findOrCreate("+9199000" + (System.nanoTime() % 100000)).id();
        // FR-014: the user said they do not know. The resolver uses noon to place
        // the instant, but the civil column must stay empty rather than claim a
        // time nobody gave.
        ResolvedBirth resolved = new BirthMomentResolver(new TimeshapeTimeZoneResolver())
                .resolve(GHAZIPUR, BIRTH_DATE, null, null);
        births.save(userId, "No Time", "Ghazipur", resolved);

        Integer nulls = new JdbcTemplate(dataSource).queryForObject(
                "SELECT birth_time IS NULL FROM birth_data WHERE user_id = ?", Integer.class, userId);

        assertThat(nulls).isEqualTo(1);
        assertThat(births.load(userId).orElseThrow().resolved().birthTimeKnown()).isFalse();
    }

    @Test
    @DisplayName("and it still round-trips through the store")
    void roundTripsToo() {
        long userId = seed();

        StoredBirth loaded = births.load(userId).orElseThrow();

        assertThat(loaded.resolved().localDateTime().toLocalTime()).isEqualTo(BIRTH_TIME);
        assertThat(loaded.resolved().localDateTime().toLocalDate()).isEqualTo(BIRTH_DATE);
        assertThat(loaded.resolved().zoneId()).isEqualTo(ZoneId.of("Asia/Kolkata"));
    }
}
