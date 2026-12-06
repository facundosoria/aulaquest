package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.ArchivedCohortGuard;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Centralizes the authorization rules over a cohort so the content services
 * (sections and, later, activities) share a single, testable policy.
 */
@Component
public class SectionAccessPolicy {

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Persistence repository for Course Cohort Professor assignments. */
    private final CourseCohortProfessorRepository courseCohortProfessorRepository;

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Resolves cross-cohort permission scopes. */
    private final CohortMembershipResolver membershipResolver;

    /** Cohort assignment roles allowed to write on the cohort content. */
    private static final List<CohortProfessorRole> WRITE_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /**
     * Creates the policy with its persistence and security dependencies.
     * @param cohortRepository persistence for Course Cohorts
     * @param professorRepository persistence for cohort professor assignments
     * @param enrollmentRepo persistence for enrollments
     * @param cohortMembershipResolver resolver for cross-cohort permission scopes
     */
    public SectionAccessPolicy(CourseCohortRepository cohortRepository,
                               CourseCohortProfessorRepository professorRepository,
                               EnrollmentRepository enrollmentRepo,
                               CohortMembershipResolver cohortMembershipResolver) {
        this.courseCohortRepository = cohortRepository;
        this.courseCohortProfessorRepository = professorRepository;
        this.enrollmentRepository = enrollmentRepo;
        this.membershipResolver = cohortMembershipResolver;
    }

    /**
     * Loads an active cohort or fails with 404 when it is missing or inactive.
     * @param courseCohortId Course Cohort identifier
     * @return the active cohort
     */
    public CourseCohort requireActiveCohort(UUID courseCohortId) {
        return courseCohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, "Course Cohort not found"));
    }

    /**
     * Fails with 403 when the given user cannot write on the cohort content,
     * and with 409 when the cohort is archived and therefore read-only.
     * @param courseCohortId Course Cohort identifier
     * @param userId authenticated user identifier
     */
    public void assertCanWrite(UUID courseCohortId, UUID userId) {
        boolean canWrite = courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        courseCohortId, userId, WRITE_ROLES)
                || membershipResolver.canWriteAnyCohortContent();
        if (!canWrite) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "User is not allowed to manage this Course Cohort");
        }
        if (courseCohortRepository.existsByIdAndStatus(courseCohortId, CohortStatus.ARCHIVED)) {
            throw ArchivedCohortGuard.readOnly();
        }
    }

    /** @return whether the caller may write content across cohorts */
    public boolean canWriteAnyCohortContent() {
        return membershipResolver.canWriteAnyCohortContent();
    }

    /** @return whether the caller may replay availability across cohorts */
    public boolean canReplayAnyCohortAvailability() {
        return membershipResolver.canReplayAnyCohortAvailability();
    }

    /**
     * Indicates whether the user is teaching staff of the cohort (manager or
     * any professor, including read-only) and may see hidden sections.
     * @param courseCohortId Course Cohort identifier
     * @param userId authenticated user identifier
     * @return true when the user is teaching staff of the cohort
     */
    public boolean isTeacherViewer(UUID courseCohortId, UUID userId) {
        return membershipResolver.canReadAnyCohort()
                || courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndActiveTrue(courseCohortId, userId);
    }

    /**
     * Indicates whether the user is a student with an active enrollment in the
     * cohort, and therefore may see only visible sections.
     * @param courseCohortId Course Cohort identifier
     * @param userId authenticated user identifier
     * @return true when the user is an enrolled student of the cohort
     */
    public boolean isStudentViewer(UUID courseCohortId, UUID userId) {
        // Solo una matrícula activa y VALIDATED habilita el acceso: una matrícula
        // PENDING (auto-inscripción fuera del roster) o REJECTED no debe ver contenido.
        return enrollmentRepository
                .existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
                        courseCohortId, userId, EnrollmentStatus.VALIDATED);
    }
}
