package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Counts the attempts of a course that are still open (issue #125). */
@Service
public class OpenAttemptCountService {

    /** Open states; a Tema 05 partial correction keeps the attempt SUBMITTED. */
    static final Set<AttemptStatus> OPEN_STATUSES = Set.of(
            AttemptStatus.PROVISIONING,
            AttemptStatus.STARTED,
            AttemptStatus.SUBMITTED,
            AttemptStatus.EVALUATING,
            AttemptStatus.PENDING_MANUAL);

    /** Attempt persistence. */
    private final AttemptRepository attempts;

    /** Creates the open attempt count use case.
     * @param attemptRepository attempt persistence
     */
    public OpenAttemptCountService(AttemptRepository attemptRepository) {
        this.attempts = attemptRepository;
    }

    /** Counts open attempts of a course or one challenge, in one organization.
     * The organization always narrows it, so no caller sees another one.
     * @param organizationId organization the caller acts for
     * @param courseId course or cohort identifier
     * @param challengeId challenge to count, or null for the whole course
     * @return number of open attempts
     */
    @Transactional(readOnly = true)
    public long countOpen(UUID organizationId, UUID courseId, UUID challengeId) {
        if (challengeId == null) {
            return attempts.countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
                    organizationId, courseId, OPEN_STATUSES);
        }
        return attempts.countByOrganizationIdAndCourseIdAndChallengeIdAndStatusInAndDeletedAtIsNull(
                organizationId, courseId, challengeId, OPEN_STATUSES);
    }
}
