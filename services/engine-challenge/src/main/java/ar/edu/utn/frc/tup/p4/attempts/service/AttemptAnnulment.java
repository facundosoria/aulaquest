package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and applies externally requested attempt annulments. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptAnnulment {
    /** Locked attempt lookup for route-context validation. */
    private final AttemptRepository attempts;
    /** Fresh teaching assignment lookup for staff authorization. */
    private final CourseAccessClient courseAccess;
    /** Exceptional closure transition owner. */
    private final AttemptExceptionalClosure closures;

    /** Creates the annulment use case.
     * @param attemptRepository attempt lookup
     * @param exceptionalClosure closure transition owner
     * @param courseAccessClient teaching assignment lookup
     */
    public AttemptAnnulment(AttemptRepository attemptRepository, AttemptExceptionalClosure exceptionalClosure,
            CourseAccessClient courseAccessClient) {
        attempts = attemptRepository;
        courseAccess = courseAccessClient;
        closures = exceptionalClosure;
    }

    /** Annuls an attempt if it belongs to the challenge and is still open.
     * @param challengeId challenge from the route
     * @param attemptId attempt to annul
     * @param reason reason supplied by staff
     * @param performer authenticated staff actor
     * @param organizationId the actor's organization
     * @return the updated attempt
     */
    @Transactional
    public AttemptEntity annul(UUID challengeId, UUID attemptId, String reason, ClosurePerformer performer,
            UUID organizationId) {
        AttemptEntity attempt = attempts.findByIdAndOrganizationIdForUpdate(attemptId, organizationId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!attempt.belongsTo(organizationId)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (!attempt.getChallengeId().equals(challengeId)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (!ClosurePerformer.ROLE_ADMIN.equals(performer.role())
                && !courseAccess.isEditorOf(performer.userId(), attempt.getCourseId(), organizationId)) {
            throw new CourseAccessDeniedException("Staff has no editing assignment in course " + attempt.getCourseId());
        }
        if (isClosed(attempt.getStatus())) {
            throw new AttemptAlreadyClosedException(attemptId, attempt.getStatus());
        }
        if (neverSubmitted(attempt)) {
            // Nothing was handed in or graded, so the annulled attempt is not a used attempt:
            // the student keeps the retry the cancelled opening or workspace would have cost.
            attempt.setCountsTowardBudget(Boolean.FALSE);
        }
        closures.closeAsCancelled(attemptId, reason, performer);
        return attempt;
    }

    private boolean neverSubmitted(AttemptEntity attempt) {
        return (attempt.getStatus() == AttemptStatus.PROVISIONING || attempt.getStatus() == AttemptStatus.STARTED)
                && attempt.getSubmittedAt() == null;
    }

    private boolean isClosed(AttemptStatus status) {
        return status == AttemptStatus.COMPLETED || status == AttemptStatus.FAILED;
    }
}
