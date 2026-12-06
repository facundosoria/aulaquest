package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.GradeRevisionConflictResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.GradeRevisionResponse;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

/** Staff reads of grade revisions: one attempt's history and the backlog left for manual resolution. */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradeRevisionQueries {
    /** Revised attempts. */
    private final AttemptRepository attempts;
    /** Received revisions. */
    private final AttemptGradeRevisionRepository revisions;
    /** Contradictory receipts. */
    private final AttemptGradeRevisionConflictRepository contradictions;
    /** Professor-course assignment validation. */
    @Qualifier("readCourseAccessClient")
    private final CourseAccessClient courseAccess;
    /** Time that decides which pending revisions are old. */
    private final Clock clock;

    /**
     * Lists every revision received for an attempt, in academic order.
     *
     * @param challengeId challenge from the route
     * @param attemptId attempt from the route
     * @param caller professor or administrator
     * @return revisions with their application state
     */
    @Transactional(readOnly = true)
    public List<GradeRevisionResponse> attemptHistory(UUID challengeId, UUID attemptId, CurrentUser caller) {
        AttemptEntity attempt = routed(challengeId, attemptId, caller.organizationId());
        if (!caller.admin() && !courseAccess.belongsToProfessor(
                caller.id(), attempt.getCourseId(), attempt.getOrganizationId())) {
            throw new CourseAccessDeniedException(
                    "Professor " + caller.id() + " is not assigned to course " + attempt.getCourseId());
        }
        return revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId).stream()
                .map(GradeRevisionQueries::view).toList();
    }

    // Another organization's attempt reads as missing, like one that does not exist.
    private AttemptEntity routed(UUID challengeId, UUID attemptId, UUID organizationId) {
        return attempts.findById(attemptId)
                .filter(found -> found.getChallengeId().equals(challengeId))
                .filter(found -> found.belongsTo(organizationId))
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    /**
     * Lists revisions in one state received before a minimum age, oldest first.
     *
     * @param status PENDING, APPLIED, SUPERSEDED or CONFLICT; any other value matches nothing
     * @param organizationId organization of the caller
     * @param minimumAge only revisions received at least this long ago
     * @param page bounded page
     * @return matching revisions
     */
    @Transactional(readOnly = true)
    public Page<GradeRevisionResponse> byStatus(String status, Duration minimumAge, UUID organizationId,
            Pageable page) {
        return revisions.findByOrganizationAndStatusBefore(
                organizationId, status, clock.instant().minus(minimumAge), page).map(GradeRevisionQueries::view);
    }

    /**
     * Lists contradictory receipts, newest first.
     *
     * @param organizationId organization of the caller
     * @param page bounded page
     * @return contradictions
     */
    @Transactional(readOnly = true)
    public Page<GradeRevisionConflictResponse> conflicts(UUID organizationId, Pageable page) {
        return contradictions.findByOrganization(organizationId, page).map(GradeRevisionQueries::conflictView);
    }

    /**
     * Summarizes the revision the current result comes from, for the attempt result query.
     *
     * @param attemptId attempt whose result is shown
     * @return current revision summary, or null when no revision has been received
     */
    @Transactional(readOnly = true)
    public AttemptRectificationSummaryResponse summary(UUID attemptId) {
        return AttemptRectificationSummaries.summarize(
                revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(attemptId));
    }

    private static GradeRevisionResponse view(AttemptGradeRevisionEntity row) {
        return new GradeRevisionResponse(row.getAttemptId(), row.getSource(), row.getSourceRevision(),
                row.getSourceAuditId(), row.getSourceEventId(), row.getPreviousQuality(), row.getQuality(),
                row.getPreviousScore(), row.getProposedScore(), row.getPreviousVerdict(), row.getProposedVerdict(),
                row.getPreviousCoins(), row.getProposedCoins(), row.getPreviousExperience(), row.getProposedExperience(),
                row.getReason(), row.getPerformedByUserId(), row.getRectifiedAt(),
                row.getReceivedAt(), row.getApplicationStatus(), row.getStatusUpdatedAt(), row.getConflictReason(),
                row.isMinimumsWaived());
    }

    private static GradeRevisionConflictResponse conflictView(AttemptGradeRevisionConflictEntity row) {
        return new GradeRevisionConflictResponse(row.getAttemptId(), row.getSource(), row.getSourceRevision(),
                row.getSourceEventId(), row.getSourceAuditId(), row.getQuality(), row.getReason(),
                row.getDetectedAt());
    }
}
