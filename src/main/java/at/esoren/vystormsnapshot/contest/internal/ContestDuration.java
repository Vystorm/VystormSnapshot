package at.esoren.vystormsnapshot.contest.internal;

/** Formats contest time in whole hours and minutes. Any thread. Internal, not API. */
public final class ContestDuration {
    private ContestDuration() {}

    /** "2 h 15 min", "45 min". Internal, not API. */
    public static String format(long minutes) {
        long h = minutes / 60, m = minutes % 60;
        return h > 0 ? h + " h" + (m > 0 ? " " + m + " min" : "") : m + " min";
    }
}
