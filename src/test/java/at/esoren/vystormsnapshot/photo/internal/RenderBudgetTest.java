package at.esoren.vystormsnapshot.photo.internal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Checks how active photos share a tick. Any thread. */
class RenderBudgetTest {
    @Test void givenOneJob_whenDividingRows_thenItGetsTheWholeBudget() {
        assertEquals(8, RenderBudget.rows(8, 1));
    }

    @Test void givenMoreJobsThanRows_whenDividingRows_thenAtLeastOneRowIsAllocated() {
        assertEquals(1, RenderBudget.rows(2, 3));
    }

    @Test void givenUnevenRowCount_whenDividingRows_thenRemainderStaysForLaterJobs() {
        assertEquals(2, RenderBudget.rows(8, 3));
        assertEquals(3, RenderBudget.rows(6, 2));
    }

    @Test void givenHalfMillisecond_whenConverted_thenBudgetIsInNanoseconds() {
        assertEquals(500_000L, RenderBudget.nanos(0.5));
    }

    @Test void givenFractionalNanosecond_whenConverted_thenFractionIsTruncated() {
        assertEquals(1_000_000L, RenderBudget.nanos(1.0000009));
    }

    @Test void givenThreeJobs_whenSplittingTime_thenOnlyRemainingTimeIsShared() {
        assertEquals(110, RenderBudget.deadline(100, 132, 3));
    }

    @Test void givenLastJob_whenSplittingTime_thenItGetsTheOriginalDeadline() {
        assertEquals(132, RenderBudget.deadline(121, 132, 1));
    }
}
