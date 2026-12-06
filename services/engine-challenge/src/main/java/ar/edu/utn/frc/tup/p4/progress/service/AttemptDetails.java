package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;

/**
 * Maps an attempt row into the attempt detail every history and grade view returns.
 *
 * <p>Single owner of the mapping: the student history, the professor review and the grade views
 * read the same fields from here, including the resolution time. They only differ in the
 * accounting facts they attach, which travel as {@code null} where a view does not read them, and
 * in the results they hide before calling this mapper.
 */
@SuppressWarnings("PMD.CommentSize")
final class AttemptDetails {
    private AttemptDetails() {
    }

    /**
     * Builds one attempt detail.
     *
     * @param attempt attempt being described, in any state
     * @param result academic result visible to the caller, or {@code null} when hidden or absent
     * @param practicalChallenge whether the attempt belongs to a practical challenge
     * @param outcomes post-closure facts attached to the attempt; the rectification is dropped with a hidden result
     * @return the mapped detail
     */
    static AttemptDetailResponse of(
            AttemptEntity attempt,
            AttemptResultEntity result,
            boolean practicalChallenge,
            AttemptOutcomes outcomes) {
        Long durationMinutes = ProgressRules.durationMinutes(attempt, practicalChallenge);
        Long resolutionSeconds = attempt.getResolutionDurationSeconds();
        AttemptProvisioningPhase phase = provisioningPhase(attempt, outcomes);
        if (attempt.getClosureReason() != null) {
            return new AttemptDetailResponse(
                    attempt.getId(), attempt.getAttemptNumber(), attempt.getCategory(), attempt.getStatus(),
                    attempt.getStartedAt(), attempt.getCompletedAt(), attempt.getSubmittedAt(), durationMinutes,
                    resolutionSeconds, null, null, null, null,
                    Boolean.TRUE.equals(attempt.getIsLate()), attempt.getClosureReason(), outcomes.rejection(),
                    outcomes.confirmation(), outcomes.reversal(), attempt.getWorkspacePreparationError(),
                    attempt.getWorkspacePreparationFailedAt(), null, phase);
        }
        BigDecimal score = result == null ? null : result.getScore();
        return new AttemptDetailResponse(
                attempt.getId(), attempt.getAttemptNumber(), attempt.getCategory(), attempt.getStatus(),
                attempt.getStartedAt(), attempt.getCompletedAt(), attempt.getSubmittedAt(), durationMinutes,
                resolutionSeconds, score, score,
                result == null ? null : result.getStatus(), result == null ? null : result.getEvaluatedAt(),
                Boolean.TRUE.equals(attempt.getIsLate()), null, outcomes.rejection(), outcomes.confirmation(),
                outcomes.reversal(), attempt.getWorkspacePreparationError(), attempt.getWorkspacePreparationFailedAt(),
                result == null ? null : outcomes.rectification(), phase);
    }

    private static AttemptProvisioningPhase provisioningPhase(AttemptEntity attempt, AttemptOutcomes outcomes) {
        if (attempt.isReleaseReconciliationRequired()) {
            // A real Accounting release debt stays visible even on a staff annulment; hiding it
            // would leave a compensation the operators still owe silently unresolved.
            return AttemptProvisioningPhase.COMPENSATION_REJECTED;
        }
        AttemptProvisioningPhase compensation = AttemptProvisioningPhase.compensation(
                new AttemptProvisioningPhase.CompensationFacts(attempt.getStatus(), attempt.getCountsTowardBudget(),
                        attempt.getCategory(), attempt.getClosureReason(),
                        new AttemptProvisioningPhase.CompensationSignals(
                                Boolean.TRUE.equals(attempt.getStaffAnnulled()),
                                attempt.getReservationRequestedAt() != null
                                        || attempt.getReservationConfirmedAt() != null,
                                outcomes.confirmation() != null, outcomes.rejection() != null)));
        return compensation != null ? compensation
                : AttemptProvisioningPhase.pendingOrActive(attempt.getStatus(), attempt.getCountsTowardBudget(),
                        attempt.getWorkspaceReadyAt(), attempt.getActivationStartedAt());
    }
}
