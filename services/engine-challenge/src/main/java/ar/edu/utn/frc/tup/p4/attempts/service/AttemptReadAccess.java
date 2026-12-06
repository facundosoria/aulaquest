package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import org.springframework.beans.factory.annotation.Qualifier;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * Shared read authorization, pinned version lookup, and result visibility
 * masking for attempt outcome queries.
 */
@RequiredArgsConstructor
public final class AttemptReadAccess {
    /** Attempt storage. */
    private final AttemptRepository attempts;
    /** Challenge existence validation. */
    private final ChallengeRepository challenges;
    /** Pinned challenge version lookup for visibility masking. */
    private final ChallengeVersionRepository versions;
    /** Professor-course assignment validation, from the read-only cached client. */
    @Qualifier("readCourseAccessClient")
    private final CourseAccessClient courseAccess;
    /** Application clock for visibility deadline checks. */
    private final Clock clock;

    /* Resolves an attempt and enforces ownership and course-assignment rules. */
    AttemptEntity authorizedAttempt(
            UUID attemptId,
            UUID callerId,
            UUID callerOrganization,
            boolean isStudent,
            boolean requiresCourseAccess) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (callerOrganization == null || !attempt.belongsTo(callerOrganization)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (attempt.getChallengeId() == null || !challenges.existsById(attempt.getChallengeId())) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (isStudent && !Objects.equals(callerId, attempt.getStudentId())) {
            throw new AttemptOwnershipException();
        }
        if (requiresCourseAccess && !courseAccess.belongsToProfessor(
                callerId, attempt.getCourseId(), attempt.getOrganizationId())) {
            throw new CourseAccessDeniedException(
                    "Professor " + callerId + " is not assigned to course " + attempt.getCourseId());
        }
        return attempt;
    }

    /**
     * Loads the challenge version pinned to the attempt, or null if absent.
     *
     * @param attempt attempt entity
     * @return pinned version entity or null
     */
    public ChallengeVersionEntity pinnedVersion(AttemptEntity attempt) {
        if (attempt.getChallengeVersionId() == null) {
            return null;
        }
        return versions.findById(attempt.getChallengeVersionId()).orElse(null);
    }

    /**
     * Determines whether results should be masked for a student caller at the
     * current instant.
     *
     * @param attempt attempt entity
     * @param version pinned challenge version, or null
     * @return true when results must remain hidden
     */
    public boolean shouldMaskResults(AttemptEntity attempt, ChallengeVersionEntity version) {
        return NodeParameterRules.resultsHidden(attempt, version, clock);
    }
}
