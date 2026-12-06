package ar.edu.utn.frc.tup.p4.assessment.review.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A teacher's review mark on an attempt (CON-501 review flow).
 *
 * <p>A mark is not a machine signal: the professor writes it, signs it and moves it
 * through {@link State}. It carries no grade and never writes the attempt score. The
 * signals of CON-501 stay {@code REVIEW}; this record is the human decision.
 *
 * @param markId the mark
 * @param attemptId the marked attempt
 * @param motive what the professor determined
 * @param severity how much it weighs
 * @param state where the review stands
 * @param rationale the written argument, required
 * @param evidenceEventIds the facts that support it
 * @param createdBy the professor who wrote it
 * @param createdAt when it was written
 * @param confirmedAt when it became {@code CONFIRMED}, or null
 * @param updatedAt the last change
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptReviewMark(UUID markId, String attemptId, Motive motive, Severity severity, State state,
        String rationale, List<UUID> evidenceEventIds, String createdBy, Instant createdAt, Instant confirmedAt,
        Instant updatedAt) {

    /** What the professor determined. */
    public enum Motive {
        /** Code that never came from the work the evidence observed. */
        EXTERNAL_COPY,
        /** AI assistance the course did not allow to be used that way. */
        UNDECLARED_AI_USE,
        /** Another person or another machine resolved the attempt. */
        IMPERSONATION,
        /** The work happened, but the record does not describe how. */
        INCOMPLETE_EVIDENCE,
        /** Anything else, explained only in the rationale. */
        OTHER;

        /**
         * Reads a motive code.
         * @param value the wire code
         * @return the motive
         * @throws IllegalArgumentException when the code is unknown
         */
        public static Motive parse(String value) {
            return valueOf(require(value));
        }
    }

    /** How much the mark weighs. */
    public enum Severity {
        /** Worth saying, no reply required. */
        OBSERVATION,
        /** A pattern that suggests copying; the student is asked for their account. */
        SUSPICION,
        /** Goes to the academic process. */
        SERIOUS;

        /**
         * Reads a severity code.
         * @param value the wire code
         * @return the severity
         * @throws IllegalArgumentException when the code is unknown
         */
        public static Severity parse(String value) {
            return valueOf(require(value));
        }

        /**
         * Whether the severity needs more than one fact behind it.
         * @return true for every severity above an observation
         */
        public boolean requiresCorroboration() {
            return this != OBSERVATION;
        }
    }

    /** Where the review stands. */
    public enum State {
        /** Written, not yet affirmed: invisible to the student. */
        OPEN,
        /** Affirmed by the professor: visible to the student. */
        CONFIRMED,
        /** Withdrawn: never shown, and hidden again if it had been. */
        DISMISSED,
        /** The student contested it. */
        APPEALED;

        /**
         * Reads a state code.
         * @param value the wire code
         * @return the state
         * @throws IllegalArgumentException when the code is unknown
         */
        public static State parse(String value) {
            return valueOf(require(value));
        }

        /**
         * Whether a transition is allowed from this state.
         * @param target the next state
         * @return true when the move is documented
         */
        public boolean canMoveTo(State target) {
            return switch (this) {
                case OPEN -> target == CONFIRMED || target == DISMISSED;
                case CONFIRMED -> target == APPEALED || target == DISMISSED;
                case APPEALED -> target == CONFIRMED || target == DISMISSED;
                case DISMISSED -> false;
            };
        }

        /**
         * Whether the student sees a mark in this state.
         * @return true for the states a student may read
         */
        public boolean isVisibleToStudent() {
            return this == CONFIRMED || this == APPEALED;
        }
    }

    private static String require(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A review mark code is required.");
        }
        return value.strip();
    }
}
