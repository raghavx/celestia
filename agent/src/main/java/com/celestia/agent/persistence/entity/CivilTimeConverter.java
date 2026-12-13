package com.celestia.agent.persistence.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * A civil time-of-day, stored as text so no clock, zone or calendar can touch it.
 *
 * <p><b>Why a converter rather than letting Hibernate map {@code LocalTime}.</b>
 * {@code hibernate.jdbc.time_zone=UTC} is load-bearing for {@code birth_utc}: it
 * is an {@code Instant} in a {@code DATETIME} column, which carries no zone of its
 * own and cannot be a {@code TIMESTAMP} because that type starts in 1970 and
 * births predate it. But Hibernate applied the same setting to
 * {@code birth_time} — a {@code LocalTime} with no instant in it at all — binding
 * it through a UTC calendar. A birth at 18:35 in Asia/Kolkata was written as
 * 13:05.
 *
 * <p><b>Nothing looked broken, which is why it lasted.</b> The chart is computed
 * from {@code birth_utc} and was always correct, and the value round-tripped
 * because the same shift was applied in both directions — so
 * {@code BirthDataStoreIT}'s lossless-round-trip assertion passed over it. What
 * was actually wrong: the row contradicted itself (13:05 civil plus the recorded
 * {@code +05:30} is 07:35 UTC, not the 13:05 UTC stored beside it), and the
 * civil value's meaning depended on the JVM's zone — so writing in one zone and
 * reading in another moves every birth time ever stored.
 *
 * <p>Binding text sidesteps the calendar entirely. MySQL coerces
 * {@code 'HH:mm:ss'} into a {@code TIME} column on the way in and hands it back
 * as the same text on the way out, so the stored value is the civil time and
 * nothing else. {@code CivilTimeStorageIT} asserts the <b>raw</b> column, because
 * a round-trip cannot tell the difference.
 */
@Converter
public class CivilTimeConverter implements AttributeConverter<LocalTime, String> {

    /** Seconds always present, so the text matches what MySQL renders back. */
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Override
    public String convertToDatabaseColumn(LocalTime attribute) {
        return attribute == null ? null : attribute.format(FORMAT);
    }

    @Override
    public LocalTime convertToEntityAttribute(String column) {
        // MySQL's TIME renders as HH:mm:ss, but a driver or a hand-written row may
        // give HH:mm — LocalTime.parse accepts both.
        return column == null || column.isBlank() ? null : LocalTime.parse(column.trim());
    }
}
