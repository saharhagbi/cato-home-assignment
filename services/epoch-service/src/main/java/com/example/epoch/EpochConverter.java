package com.example.epoch;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** Converts an ISO-8601 date-time string to Unix epoch seconds. Pure function, no state. */
final class EpochConverter {

    static final String MISSING = "field 'date' is required";
    static final String NO_OFFSET =
            "field 'date' has no UTC offset; use 'Z' or an offset such as '+02:00'";
    static final String NOT_A_DATE_TIME =
            "field 'date' must be an ISO-8601 date-time with a UTC offset,"
                    + " e.g. 2026-06-15T10:00:00Z";

    private EpochConverter() {}

    /**
     * Accepts date-times with an offset ({@code Z} or {@code +02:00}) and any number of fractional
     * digits. Fractions are floored, so {@code 1969-12-31T23:59:59.5Z} is -1.
     *
     * @throws InvalidDateException with a client-facing reason when {@code date} is unusable
     */
    static long toEpochSeconds(String date) {
        if (date == null) {
            throw new InvalidDateException(MISSING);
        }
        try {
            return OffsetDateTime.parse(date).toEpochSecond();
        } catch (DateTimeParseException e) {
            throw new InvalidDateException(lacksOffset(date) ? NO_OFFSET : NOT_A_DATE_TIME);
        }
    }

    // A date-time without an offset is ambiguous rather than malformed: tell the client exactly
    // that instead of silently assuming UTC.
    private static boolean lacksOffset(String date) {
        try {
            LocalDateTime.parse(date);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
