package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseArchiveReadinessResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ArchiveReadinessUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseArchiveCounts;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

/** Determines whether the engine has pending academic work for a cohort. */
@Service
public class CourseArchiveReadinessService {

    /** Final academic verdicts, including a graded failure. */
    private static final Set<AcademicResultStatus> DEFINITIVE_STATUSES =
            Set.of(AcademicResultStatus.PASSED, AcademicResultStatus.FAILED);

    /** Attempt and result aggregate queries. */
    private final AttemptRepository attempts;

    /** Creates the archive-readiness use case.
     * @param repository attempt persistence
     */
    public CourseArchiveReadinessService(AttemptRepository repository) {
        this.attempts = repository;
    }

    /** Uses one statement to avoid mixing concurrent correction snapshots.
     * @param organizationId organization owning the records
     * @param courseId Courses courseCohortId
     * @return readiness and course-wide counters
     * @throws ArchiveReadinessUnavailableException if persistence cannot answer
     */
    public CourseArchiveReadinessResponse summarize(UUID organizationId, UUID courseId) {
        try {
            CourseArchiveCounts counts = attempts.summarizeArchiveReadiness(organizationId, courseId,
                    OpenAttemptCountService.OPEN_STATUSES, AttemptStatus.COMPLETED, DEFINITIVE_STATUSES);
            long open = counts.getOpenCount();
            long missing = counts.getMissingScoreCount();
            return new CourseArchiveReadinessResponse(courseId, open == 0 && missing == 0,
                    open, missing, counts.getCompletedResultCount());
        } catch (DataAccessException | TransactionException exception) {
            throw new ArchiveReadinessUnavailableException(exception);
        }
    }
}
