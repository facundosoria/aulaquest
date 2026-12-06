package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.util.Locale;

/**
 * How a practical rubric criterion was evaluated.
 *
 * <p>Practical owns it. The engine stores it to explain the criterion and never uses
 * it to compute the grade.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CriterionSource {
    /** An automatic, reproducible check. */
    DETERMINISTIC,
    /** A judgement produced by a model or a person. */
    NON_DETERMINISTIC;

    /**
     * Reads a published source name.
     *
     * <p>An absent or unknown value stays null instead of failing the correction:
     * a source Practical adds later must never block a grade it already computed.
     *
     * @param stored published value, or null
     * @return the matching source, or null when absent or unknown
     */
    public static CriterionSource fromStored(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return valueOf(stored.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
