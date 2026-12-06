package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import java.util.Objects;
import java.util.Optional;

/** Pure predicates that decide how a correction callback is handled. */
final class AttemptCallbackPolicy {
    private AttemptCallbackPolicy() {
    }

    /** Whether a stored result was produced by this same callback.
     * @param stored result already registered for the attempt, if any
     * @param idempotencyKey callback identity
     * @return true when the callback is a repeated delivery
     */
    static boolean isDuplicateCallback(Optional<AttemptResultEntity> stored, String idempotencyKey) {
        return stored.isPresent() && Objects.equals(stored.get().getIdempotencyKey(), idempotencyKey);
    }

    /** Whether the attempt is a provisional timeout submission.
     * @param attempt attempt awaiting its authoritative finalization
     * @return true when a callback must wait for the finalization
     */
    static boolean awaitsFinalization(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.SUBMITTED
                && Boolean.TRUE.equals(attempt.getFinalizationPending());
    }

    /** Whether the automatic score still requires the professor.
     * @param compilationFailure whether the correction is a compilation failure
     * @param challenge challenge that owns the attempt
     * @param gradingMode configured grading mode
     * @return true when the attempt must wait for a manual grade
     */
    static boolean needsManualGrading(boolean compilationFailure, ChallengeEntity challenge,
            GradingMode gradingMode) {
        return !compilationFailure && challenge.getType() != ChallengeType.THEORETICAL
                && (gradingMode == GradingMode.MANUAL || gradingMode == GradingMode.MIXED);
    }

    /** Whether an announced evaluation or tutor configuration requires waiting.
     * @param aiInput resolved AI input
     * @param tutorEnabled whether tutor AI evaluation is enabled for the attempt
     * @param tutorWaitEnabled whether the unannounced wait is configured
     * @return true when the AI wait can be deferred
     */
    static boolean awaitsAiInput(AttemptRewardFinalizer.AiInput aiInput,
            boolean tutorEnabled, boolean tutorWaitEnabled) {
        if (aiInput.score() != null) {
            return false;
        }
        return aiInput.state() == AttemptRewardFinalizer.AiInputState.PENDING
                || (tutorEnabled && tutorWaitEnabled && aiInput.state() == AttemptRewardFinalizer.AiInputState.UNANNOUNCED);
    }
}
