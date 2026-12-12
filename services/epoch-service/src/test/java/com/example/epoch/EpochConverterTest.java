package com.example.epoch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class EpochConverterTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        // the example from the assignment
        "2026-06-15T10:00:00Z, 1781517600",
        // same instant expressed with an offset
        "2026-06-15T12:00:00+02:00, 1781517600",
        // fractions of any length, as sent by now-time-service (Java Instant.toString)
        "2026-06-15T10:00:00.123Z, 1781517600",
        "2026-06-15T10:00:00.123456Z, 1781517600",
        "2026-06-15T10:00:00.123456789Z, 1781517600",
        // fractions are floored, not truncated toward zero: half a second before 1970 is -1
        "1969-12-31T23:59:59.5Z, -1",
        "1970-01-01T00:00:00Z, 0",
    })
    void convertsDateTimesWithOffsetToEpochSeconds(String date, long expected) {
        assertThat(EpochConverter.toEpochSeconds(date)).isEqualTo(expected);
    }

    @Test
    void rejectsMissingDate() {
        assertThatThrownBy(() -> EpochConverter.toEpochSeconds(null))
                .isInstanceOf(InvalidDateException.class)
                .hasMessage("field 'date' is required");
    }

    @Test
    void rejectsDateTimeWithoutOffsetWithSpecificMessage() {
        assertThatThrownBy(() -> EpochConverter.toEpochSeconds("2026-06-15T10:00:00"))
                .isInstanceOf(InvalidDateException.class)
                .hasMessage(
                        "field 'date' has no UTC offset; use 'Z' or an offset such as '+02:00'");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "not-a-date",
                "2026-06-15",
                "1781517600",
                "2016-12-31T23:59:60Z",
                "2026-13-01T00:00:00Z",
                " 2026-06-15T10:00:00Z"
            })
    void rejectsAnythingElseWithFormatHint(String date) {
        assertThatThrownBy(() -> EpochConverter.toEpochSeconds(date))
                .isInstanceOf(InvalidDateException.class)
                .hasMessage(
                        "field 'date' must be an ISO-8601 date-time with a UTC offset,"
                                + " e.g. 2026-06-15T10:00:00Z");
    }
}
