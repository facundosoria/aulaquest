package ar.edu.utn.frc.tup.p4.attempts.integration;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Reads authoritative submission and correction facts from the practical service. */
public interface PracticalAttemptFactReader {
    /** Requires the submission instant announced by a practical event.
     * @param attemptId Motor attempt identity
     * @return authoritative submission instant
     */
    Instant submittedAt(UUID attemptId);

    /** Requires the submission instant under its owning organization.
     * @param attemptId Motor attempt identity
     * @param organizationId organization from the persisted attempt or verified event
     * @return authoritative submission instant
     */
    default Instant submittedAt(UUID attemptId, UUID organizationId) {
        return submittedAt(attemptId);
    }

    /** Reads a submission during recovery.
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

    /** Whether the practical service no longer holds the attempt at all.
     * A reader that cannot tell answers false, so the attempt keeps waiting.
     * @param attemptId Motor attempt identity
     * @return true only when the practical service reports the attempt as missing
     */
    default boolean isAttemptMissing(UUID attemptId) {
        return false;
    }

    /** Reads the latest practical correction.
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
