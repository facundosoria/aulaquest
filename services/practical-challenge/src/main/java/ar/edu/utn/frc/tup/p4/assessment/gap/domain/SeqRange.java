package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

/**
 * Inclusive range of client {@code seq} values.
 *
 * @param from first seq of the range, at least 1
 * @param to last seq of the range, not lower than {@code from}
 */
public record SeqRange(long from, long to) {

    /** First seq of a client stream (CON-001). */
    private static final long MIN_SEQ = 1L;

    /** Validates the bounds. */
    public SeqRange {
        if (from < MIN_SEQ || to < from) {
            throw new IllegalArgumentException("A seq range needs 1 <= from <= to");
        }
    }

    /**
     * Tells whether a seq lies inside the range.
     *
     * @param seq the client seq
     * @return true when {@code from <= seq <= to}
     */
    public boolean contains(long seq) {
        return seq >= from && seq <= to;
    }

    /**
     * Counts the seq values of the range.
     *
     * @return {@code to - from + 1}
     */
    public long length() {
        return to - from + 1;
    }
}
