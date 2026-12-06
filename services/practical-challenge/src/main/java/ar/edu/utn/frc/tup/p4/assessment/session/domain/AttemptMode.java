package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.util.Locale;

/**
 * Whether an attempt is a practice or an exam. Decided by the Engine when the attempt opens and frozen
 * in the attempt. An absent value is {@link #PRACTICE} (an Engine that predates the mode never sends it); an unknown
 * non-blank value fails closed to {@link #ASSESSMENT}, so a value this service does not understand never lifts the
 * exam AI ceiling.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AttemptMode {

    /** Regular practice attempt. */
    PRACTICE,

    /** Attempt of an exam node: the AI ceiling of the challenge applies. */
    ASSESSMENT;

    /**
     * Parses a wire value.
     * @param raw the wire value, possibly null or blank
     * @return the mode; {@link #PRACTICE} when the value is null or blank, {@link #ASSESSMENT} when it is unknown
     */
    public static AttemptMode of(String raw) {
        if (raw == null || raw.isBlank()) {
            return PRACTICE;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return ASSESSMENT;
        }
    }
}
