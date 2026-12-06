package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Retries external provisioning for the saved identity, then activates it. */
@Component
public class AttemptResumption {
    /** Short attempt persistence boundaries. */
    private final AttemptOpeningTransactions transactions;
    /** External reservation and provisioning operations. */
    private final AttemptOpeningOperations operations;
    /** Same-transaction cancellation and closure outbox. */
    private final AttemptExceptionalClosure closure;

    /** Creates the provisioning resume operation.
     * @param openingTransactions short persistence boundaries
     * @param openingOperations external operations
     * @param exceptionalClosure terminal provisioning failure cancellation
     */
    public AttemptResumption(
            AttemptOpeningTransactions openingTransactions,
            AttemptOpeningOperations openingOperations,
            AttemptExceptionalClosure exceptionalClosure) {
        transactions = openingTransactions;
        operations = openingOperations;
        closure = exceptionalClosure;
    }

    /** Resumes an active attempt and activates it after remote verification.
     * @param attempt saved attempt
     * @return started or already-started attempt
     */
    public AttemptEntity resume(AttemptEntity attempt) {
        if (attempt.getStatus() == AttemptStatus.STARTED) {
            return attempt;
        }
        if (attempt.getStatus() != AttemptStatus.PROVISIONING) {
            throw new ActiveAttemptExistsException();
        }
        if (Boolean.FALSE.equals(attempt.getCountsTowardBudget())) {
            return attempt;
        }
        transactions.beginSynchronousProvisioning(attempt.getId());
        var type = transactions.challengeType(attempt.getChallengeId());
        boolean isRecovery = attempt.getCategory() == ChallengeCategory.RECOVERY;
        if (isRecovery) {
            // RECOVERY reserves nothing; settled first so a definitive rejection can cancel.
            transactions.recordReservation(attempt.getId(), List.of(), null);
            // Pinned version and node overrides supply deadline, policy and AI settings.
            var terms = transactions.provisioningTerms(attempt);
            provision(new AttemptProvisioningContext(
                    attempt.getId(), attempt.getOrganizationId(), attempt.getChallengeId(), attempt.getStudentId(), attempt.getCourseId(),
                    attempt.getCategory(), type, false, terms.deadline(), ItemReservationPolicy.unrestricted(),
                    terms.onTimeLimit(), terms.isExam(), terms.llmAllowed(),
                    terms.gradingMode(), attempt.getPublicationId(), terms.aiRoles(),
                    attempt.getCourseSectionId(), transactions.effectiveAiPolicy(attempt, terms.llmAllowed()),
                    AiPolicyRules.mode(Boolean.TRUE.equals(terms.isExam()))), type);
            return requireStarted(transactions.activate(attempt.getId(), type, List.of(), null));
        }
        // Pinned version and node overrides supply deadline, stake, items and AI settings.
        var terms = transactions.provisioningTerms(attempt);
        boolean llmAllowed = type == ChallengeType.PRACTICAL
                ? transactions.freezeTutor(attempt.getId(), terms.llmAllowed())
                : terms.llmAllowed();
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                attempt.getId(), attempt.getOrganizationId(), attempt.getChallengeId(), attempt.getStudentId(), attempt.getCourseId(),
                attempt.getCategory(), type, terms.lifeAtStake(), terms.deadline(), terms.itemPolicy(),
                terms.onTimeLimit(), terms.isExam(), llmAllowed, terms.gradingMode(),
                attempt.getPublicationId(), terms.aiRoles(), attempt.getCourseSectionId(),
                type == ChallengeType.PRACTICAL
                        ? transactions.freezeAiPolicy(attempt.getId(), llmAllowed)
                        : transactions.effectiveAiPolicy(attempt, llmAllowed),
                AiPolicyRules.mode(Boolean.TRUE.equals(terms.isExam())));
        ReservationOutcome reservation = operations.reserve(context);
        AttemptEntity reserved = transactions.recordReservation(
                attempt.getId(), reservation.reservedItems(), reservation.lifeHoldId());
        if (reserved != null && reserved.getStatus() == AttemptStatus.STARTED) {
            return reserved;
        }
        provision(context, type);
        return requireStarted(
                transactions.activate(attempt.getId(), type, reservation.reservedItems(), reservation.lifeHoldId()));
    }

    /** Refuses to report an attempt closed before it could start.
     * The cancellation commits with the activation transaction, so the
     * failure is raised outside it.
     * @param attempt attempt the activation returned
     * @return the started attempt
     */
    private static AttemptEntity requireStarted(AttemptEntity attempt) {
        if (attempt.getStatus() != AttemptStatus.STARTED) {
            throw new AttemptAlreadyClosedException(attempt.getId(), attempt.getStatus());
        }
        return attempt;
    }

    private void provision(AttemptProvisioningContext context, ChallengeType type) {
        try {
            operations.provision(context);
        } catch (PracticalAttemptProvisioningException failure) {
            if (type == ChallengeType.PRACTICAL) {
                String cause = failure.upstreamCode();
                transactions.recordPracticalWorkspaceFailure(context.attemptId(), cause, failure.upstreamHttpStatus());
                if (failure.closesProvisioning() || isDefinitiveRejection(failure) || isUnavailable(failure)) {
                    // A terminal state, a definitive rejection or an unavailable
                    // provider (503, workspace never started) closes the row: left
                    // in PROVISIONING it would hold the student's life until the
                    // next opening: the stale sweep skips rows whose reservation
                    // was requested. It spends no retry budget; the closure event
                    // releases the hold and the next opening starts a new identity.
                    closure.closeProvisioningAsCancelled(context.attemptId(), cause);
                }
            }
            throw failure;
        } catch (TheoreticalAttemptProvisioningException failure) {
            if (isDefinitiveTheoreticalRefusal(failure)) {
                // Tema 04 refuses this identity on every retry (issue #579).
                // Left in PROVISIONING the row would hold the student's life
                // until the next opening, since the stale sweep skips rows
                // whose reservation was requested; the closure releases it now.
                closure.closeProvisioningAsCancelled(context.attemptId(), failure.getCode());
            }
            throw failure;
        }
    }

    /** Tells whether Tema 04 refused this identity for good: the student is
     * outside the audience (403) or the opening got a 4xx no retry clears. The
     * client maps 401, 408, 429 and other 403s to THEORETICAL_ATTEMPT_UNAVAILABLE.
     * @param failure theoretical opening failure to classify
     * @return true when retrying this identity can never succeed
     */
    private static boolean isDefinitiveTheoreticalRefusal(TheoreticalAttemptProvisioningException failure) {
        return TheoreticalAttemptProvisioningException.NOT_AVAILABLE_FOR_STUDENT.equals(failure.getCode())
                || TheoreticalAttemptProvisioningException.REJECTED.equals(failure.getCode());
    }

    /** Tells whether the provider was unavailable when the workspace was requested.
     * @param failure provisioning failure to classify
     * @return true for the PRACTICAL_ATTEMPT_UNAVAILABLE answer
     */
    private static boolean isUnavailable(PracticalAttemptProvisioningException failure) {
        return failure.getStatus() == HttpStatus.SERVICE_UNAVAILABLE
                && "PRACTICAL_ATTEMPT_UNAVAILABLE".equals(failure.getCode());
    }

    /** Tells whether the failure is a definitive rejection of this identity:
     * BAD_GATEWAY classifies a validated problem or the permanent 4xx rejection.
     * An invalid response is excluded until Tema 05 agrees on its meaning.
     * @param failure provisioning failure to classify
     * @return true when retrying this identity can never succeed
     */
    private static boolean isDefinitiveRejection(PracticalAttemptProvisioningException failure) {
        if (failure.getStatus() != HttpStatus.BAD_GATEWAY) {
            return false;
        }
        return failure instanceof PracticalAttemptProblemException
                || "PRACTICAL_ATTEMPT_REJECTED".equals(failure.getCode());
    }
}
