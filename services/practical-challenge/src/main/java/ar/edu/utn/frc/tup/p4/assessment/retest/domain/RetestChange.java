package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.math.BigDecimal;

/**
 * How the grade of an attempt would move if its retest were applied.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestChange {

    /** The new grade is higher. */
    UP,

    /** The new grade is lower. */
    DOWN,

    /** The new grade equals the current one. */
    SAME,

    /** The attempt had no grade and this is its first one. */
    NEW,

    /** There is no new grade yet, or no current one to compare with. */
    UNKNOWN;

    /**
     * Compares two grades.
     * @param current the grade the attempt has, may be null
     * @param proposed the grade the retest gave, may be null
     * @return the movement, or {@link #UNKNOWN} when either grade is missing
     */
    public static RetestChange of(BigDecimal current, BigDecimal proposed) {
        if (current == null || proposed == null) {
            return UNKNOWN;
        }
        int order = proposed.compareTo(current);
        if (order > 0) {
            return UP;
        }
        return order < 0 ? DOWN : SAME;
    }
}
