package at.esoren.vystormsnapshot.photo.internal;

/** Divides row and time limits between unfinished photos. Any thread. Internal, not API. */
public final class RenderBudget {
    private RenderBudget() {}

    /** Internal, not API. */
    public static int rows(int remaining, int jobs) {
        return Math.max(1, remaining / jobs);
    }

    /** Internal, not API. */
    public static long nanos(double milliseconds) {
        return (long) (milliseconds * 1_000_000);
    }

    /** Internal, not API. */
    public static long deadline(long now, long end, int jobs) {
        return now + (end - now) / jobs;
    }
}
