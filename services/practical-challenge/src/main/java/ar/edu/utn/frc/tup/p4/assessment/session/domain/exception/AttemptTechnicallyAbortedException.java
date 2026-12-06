package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

import java.time.Instant;

/**
 * Thrown when an operation reaches an attempt that was technically aborted. The
 * attempt is terminal and penalty-free; the caller must navigate back to the web
 * instead of retrying a dead identity.
 */
public class AttemptTechnicallyAbortedException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Attempt that was technically aborted. */
    private final String attemptId;

    /** Stable technical reason. */
    private final String reason;

    /** Instant of the abort. */
    private final Instant abortedAt;

    /** Durable cleanup phase of the attempt repository. */
    private final String cleanupState;

    /** Stable cleanup reason, may be null. */
    private final String cleanupReason;

    /**
     * Creates the exception for a technically aborted attempt.
     * @param attempt the attempt id
     * @param technicalReason stable technical reason
     * @param abortInstant instant of the abort
     * @param cleanupPhase durable cleanup phase
     * @param cleanupDetail stable cleanup reason, may be null
     */
    public AttemptTechnicallyAbortedException(String attempt, String technicalReason, Instant abortInstant,
            String cleanupPhase, String cleanupDetail) {
        super("The practical attempt " + attempt + " was technically aborted");
        this.attemptId = attempt;
        this.reason = technicalReason;
        this.abortedAt = abortInstant;
        this.cleanupState = cleanupPhase;
        this.cleanupReason = cleanupDetail;
    }

    /**
     * Returns the attempt id.
     * @return the attempt id
     */
    public String getAttemptId() {
        return attemptId;
    }

    /**
     * Returns the stable technical reason.
     * @return the reason
     */
    public String getReason() {
        return reason;
    }

    /**
     * Returns the abort instant.
     * @return the instant
     */
    public Instant getAbortedAt() {
        return abortedAt;
    }

    /**
     * Returns the cleanup phase.
     * @return the cleanup state
     */
    public String getCleanupState() {
        return cleanupState;
    }

    /**
     * Returns the cleanup reason.
     * @return the reason, may be null
     */
    public String getCleanupReason() {
        return cleanupReason;
    }
}
