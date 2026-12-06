package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Content-specific facts and receipt identity for a recovery sweep. */
interface AttemptRecoveryStrategy {
    /** Returns the content type whose attempts this strategy recovers.
     * @return owned challenge type
     */
    ChallengeType challengeType();

    /** Reads the authoritative submission fact.
     * @param attemptId persisted attempt identity
     * @return submission time when the content service has finalized the attempt
     */
    Optional<Instant> findSubmission(UUID attemptId);

    /** Closes a started attempt the content service no longer holds.
     * Called only without a submission; by default the attempt waits.
     * @param attemptId persisted attempt identity
     * @return true when the attempt was closed because it is lost
     */
    default boolean closeIfLost(UUID attemptId) {
        return false;
    }

    /** Reads a correction fact eligible for recovery.
     * @param attemptId persisted attempt identity
     * @return correction when the content service has a usable fact
     */
    Optional<CorrectionFact> findCorrection(UUID attemptId);

    /** Formats the score portion of the deterministic receipt identity.
     * @param correction recovered correction fact
     * @return stable score token
     */
    String correctionScoreKey(CorrectionFact correction);

    /** Returns the namespace for locally generated recovery receipts.
     * @return content-specific receipt prefix
     */
    String receiptPrefix();
}
