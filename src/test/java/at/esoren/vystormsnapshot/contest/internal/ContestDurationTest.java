package at.esoren.vystormsnapshot.contest.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Checks the hour boundary in contest messages. Any thread. */
class ContestDurationTest {
    @Test void givenNoTimeLeft_whenFormatted_thenShowsZeroMinutes() {
        assertEquals("0 min", ContestDuration.format(0));
    }

    @Test void givenOneHour_whenFormatted_thenOmitsEmptyMinutes() {
        assertEquals("1 h", ContestDuration.format(60));
    }

    @Test void givenOneMinuteOverAnHour_whenFormatted_thenShowsBothUnits() {
        assertEquals("1 h 1 min", ContestDuration.format(61));
    }
}
