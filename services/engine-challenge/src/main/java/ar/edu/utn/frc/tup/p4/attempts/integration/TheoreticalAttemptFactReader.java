package ar.edu.utn.frc.tup.p4.attempts.integration;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Reads authoritative submission and correction facts from the
 * theoretical service. */
public interface TheoreticalAttemptFactReader {
    /** Reads a submission for an event or recovery sweep.
     * @param attemptId Motor attempt identity
     * @return submission instant when finalized
     */
    Optional<Instant> findSubmission(UUID attemptId);

    /** Reads a submission in its owning organization.
     * @param attemptId Motor attempt identity
     * @param organizationId organization from the persisted attempt or verified event
     * @return submission instant when finalized
     */
    default Optional<Instant> findSubmission(UUID attemptId, UUID organizationId) {
        return findSubmission(attemptId);
    }

    /** Whether the theoretical service no longer holds the attempt at all.
     * A reader that cannot tell answers false, so a pending attempt keeps waiting.
     * @param attemptId Motor attempt identity
     * @return true only when the theoretical service reports the attempt as missing
     */
    default boolean isAttemptMissing(UUID attemptId) {
        return false;
    }

    /** Whether the submission waits for a professor.
     * A reader that cannot tell answers false.
     * @param attemptId Motor attempt identity
     * @return true only when a manual correction is pending
     */
    default boolean isAwaitingManualCorrection(UUID attemptId) {
        return false;
    }

    /** Reads the final theoretical correction.
     * @param attemptId Motor attempt identity
     * @return correction when available
     */
    Optional<CorrectionFact> findCorrection(UUID attemptId);

    /** Reads a correction in its owning organization.
     * @param attemptId Motor attempt identity
     * @param organizationId organization from the persisted attempt or verified event
     * @return correction when available
     */
    default Optional<CorrectionFact> findCorrection(UUID attemptId, UUID organizationId) {
        return findCorrection(attemptId);
    }
}
