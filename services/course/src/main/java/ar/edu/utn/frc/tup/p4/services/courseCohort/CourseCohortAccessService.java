package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Authorization rules for managing the students of a Course Cohort.
 */
@Service
public class CourseCohortAccessService {

    /** Error message returned when the user lacks permissions. */
    public static final String FORBIDDEN_MESSAGE = "User lacks sufficient permissions";

    /** Course Cohort business operations. */
    private final CourseCohortService courseCohortService;

    /** Provider of the authenticated gateway user identifier. */
    private final CurrentUserProvider currentUserProvider;

    /** Rejects changes on archived cohorts. */
    private final ArchivedCohortGuard archivedCohortGuard;

    /**
     * Creates the access service.
     * @param courseCohorts Course Cohort business operations
     * @param userProvider provider of the authenticated gateway user identifier
     * @param archivedGuard rejects changes on archived cohorts
     */
    public CourseCohortAccessService(CourseCohortService courseCohorts,
                                     CurrentUserProvider userProvider,
                                     ArchivedCohortGuard archivedGuard) {
        this.courseCohortService = courseCohorts;
        this.currentUserProvider = userProvider;
        this.archivedCohortGuard = archivedGuard;
    }

    /**
     * Verifies the user can manage the students of a Course Cohort: a GESTOR
     * manages any cohort, a teacher only those where it holds an active write
     * assignment. A missing cohort raises the same generic 403 as a lack of
     * access, so its existence is never leaked.
     * @param courseCohortId identifier of the Course Cohort
     */
    public void ensureCanManage(UUID courseCohortId) {
        boolean exists = courseCohortService.exists(courseCohortId);
        if (!exists && OrganizationScope.current() != null) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND,
                    "Course Cohort not found");
        }
        if (exists
                && (courseCohortService.canManageAnyCohort()
                || courseCohortService.hasWriteAccess(courseCohortId, currentUserProvider.getUserId()))) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
    }

    /**
     * Verifies the user can read the roster of a Course Cohort. An ADMIN may
     * read cohorts in the request organization; writes remain governed by
     * {@link #ensureCanManage(UUID)}.
     * @param courseCohortId identifier of the Course Cohort
     */
    public void ensureCanRead(UUID courseCohortId) {
        boolean exists = courseCohortService.exists(courseCohortId);
        if (!exists && OrganizationScope.current() != null) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND,
                    "Course Cohort not found");
        }
        boolean organizationReadScope = courseCohortService.canManageAnyCohort()
                || (OrganizationScope.current() != null && courseCohortService.canReadAnyCohort());
        if (exists && (organizationReadScope
                || courseCohortService.hasWriteAccess(courseCohortId, currentUserProvider.getUserId()))) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
    }

    /**
     * Same as {@link #ensureCanManage(UUID)} for a change on the students of
     * the cohort, which an archived cohort no longer accepts (409).
     * @param courseCohortId identifier of the Course Cohort
     */
    public void ensureCanEdit(UUID courseCohortId) {
        ensureCanManage(courseCohortId);
        archivedCohortGuard.assertNotArchived(courseCohortId);
    }
}
