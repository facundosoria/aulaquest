package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Lists the Course Cohorts a student takes part in. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class StudentCohortService {

    /** Enrollment statuses that count as a course of the student. */
    private static final List<EnrollmentStatus> STUDENT_COURSE_STATUSES =
            List.of(EnrollmentStatus.VALIDATED, EnrollmentStatus.PENDING);

    /** Persistence repository for enrollments. */
    private final EnrollmentRepository enrollmentRepository;

    /**
     * Creates the student cohort service.
     * @param enrollments persistence for enrollments
     */
    public StudentCohortService(EnrollmentRepository enrollments) {
        this.enrollmentRepository = enrollments;
    }

    /**
     * Retrieves the enrollments of a student, optionally filtered by cohort status.
     *
     * @param studentId external student identifier
     * @param status optional cohort lifecycle status filter
     * @param pageable pagination parameters
     * @return paginated active enrollments of the student
     */
    @Transactional(readOnly = true)
    public Page<Enrollment> getCohortsForStudent(
            UUID studentId, CohortStatus status, Pageable pageable) {
        if (studentId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        return enrollmentRepository.findPageByStudent(
                studentId, STUDENT_COURSE_STATUSES, status, pageable);
    }

    /**
     * Retrieves the enrollments of a student, optionally filtered by cohort status and search pattern.
     *
     * @param studentId external student identifier
     * @param status optional cohort lifecycle status filter
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return paginated active enrollments of the student
     */
    @Transactional(readOnly = true)
    public Page<Enrollment> getCohortsForStudent(
            UUID studentId, CohortStatus status, String searchPattern, Pageable pageable) {
        if (studentId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        if (searchPattern == null || searchPattern.isBlank()) {
            return getCohortsForStudent(studentId, status, pageable);
        }
        return enrollmentRepository.findPageByStudent(
                studentId, STUDENT_COURSE_STATUSES, status, searchPattern, pageable);
    }
}
