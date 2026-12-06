package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Single source of truth for resolving the authenticated user's authorization
 * within a Course Cohort (Gestor, assigned professor or validated student).
 */
@Service
public class CohortMembershipResolver {

    /** Cohort assignment roles allowed to manage the invitation code and mutations. */
    private static final List<CohortProfessorRole> WRITE_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** Legacy role name used by compatibility authorization. */
    private static final String GESTOR_ROLE = "GESTOR";

    /** Legacy role name for platform administrators. */
    private static final String ADMIN_ROLE = "ADMIN";

    /**
     * Generic message for any cohort authorization failure. Deliberately
     * identical whether the cohort does not exist or the user simply lacks
     * access to it, so a caller cannot enumerate cohort identifiers.
     */
    public static final String FORBIDDEN_MESSAGE = "User lacks sufficient permissions";

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Persistence repository for Course Cohort Professor assignments. */
    private final CourseCohortProfessorRepository courseCohortProfessorRepository;

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Permission scopes for actions that may cross cohort assignments. */
    private final CourseCohortScopeAuthorization scopeAuthorization;

    /**
     * Creates the resolver with its dependencies.
     * @param cohortRepository persistence for Course Cohorts
     * @param cohortProfessorRepository persistence for Course Cohort Professors
     * @param enrollmentRepo persistence for Enrollments
     * @param userProvider authenticated user supplier
     * @param cohortScopeAuthorization permission scopes for cross-cohort actions
     */
    @Autowired
    public CohortMembershipResolver(CourseCohortRepository cohortRepository,
                                     CourseCohortProfessorRepository cohortProfessorRepository,
                                     EnrollmentRepository enrollmentRepo,
                                     CurrentUserProvider userProvider,
                                     CourseCohortScopeAuthorization cohortScopeAuthorization) {
        this.courseCohortRepository = cohortRepository;
        this.courseCohortProfessorRepository = cohortProfessorRepository;
        this.enrollmentRepository = enrollmentRepo;
        this.currentUserProvider = userProvider;
        this.scopeAuthorization = cohortScopeAuthorization;
    }

    /**
     * Compatibility constructor for focused tests that exercise role-only behavior.
     * @param cohortRepository persistence for Course Cohorts
     * @param cohortProfessorRepository persistence for Course Cohort Professors
     * @param enrollmentRepo persistence for Enrollments
     * @param userProvider authenticated user supplier
     */
    public CohortMembershipResolver(CourseCohortRepository cohortRepository,
                                     CourseCohortProfessorRepository cohortProfessorRepository,
                                     EnrollmentRepository enrollmentRepo,
                                     CurrentUserProvider userProvider) {
        this(cohortRepository, cohortProfessorRepository, enrollmentRepo, userProvider, null);
    }

    /**
     * Resolves the authenticated user's membership in a Course Cohort. The
     * response never distinguishes a nonexistent cohort from one the user
     * does not belong to: both cases raise the same generic 403, so cohort
     * existence is never leaked to a caller without access.
     * @param cohortId Course Cohort identifier
     * @return the resolved membership of the authenticated user
     */
    @Transactional(readOnly = true)
    public CohortMembership getMembership(UUID cohortId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId).orElse(null);
        if (cohort == null && OrganizationScope.current() != null) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND,
                    "Course Cohort not found");
        }

        if (cohort != null) {
            UUID userId = currentUserProvider.getUserId();

            Optional<CourseCohortProfessor> assignment = courseCohortProfessorRepository
                    .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohort.getId(), userId);
            if (assignment.isPresent()) {
                CohortProfessorRole professorRole = assignment.get().getRole();
                boolean canWrite = WRITE_ROLES.contains(professorRole) || canWriteAnyCohortContent();
                return new CohortMembership(
                        cohort.getId(), cohort.getStatus(), toMembershipRole(professorRole), true, canWrite);
            }

            // Global read does not replace a real teaching assignment. Keep the legacy
            // read-only role in the response so clients can still render cohort membership.
            if (canReadAnyCohort()) {
                return new CohortMembership(cohort.getId(), cohort.getStatus(),
                        CohortMembershipRole.PROFESSOR_READ_ONLY, true, canWriteAnyCohort());
            }

            Optional<Enrollment> enrollment = enrollmentRepository
                    .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), userId);
            if (enrollment.isPresent() && enrollment.get().getStatus() == EnrollmentStatus.VALIDATED) {
                return new CohortMembership(
                        cohort.getId(), cohort.getStatus(), CohortMembershipRole.STUDENT, true, false);
            }
        }

        throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
    }

    /**
     * Tells whether the caller is a platform ADMIN.
     * @return true when the authenticated user has the ADMIN role
     */
    public boolean isPlatformAdmin() {
        return currentUserProvider.isAdmin();
    }

    /** @return whether the caller may manage roster and groups across cohorts */
    public boolean canManageAnyCohort() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(GESTOR_ROLE)
                || currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canManageAnyCohort();
    }

    /** @return whether the caller may write content without a cohort assignment */
    public boolean canWriteAnyCohortContent() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canWriteAnyCohortContent();
    }

    /** @return whether the caller may change lifecycle state across cohorts */
    public boolean canChangeAnyCohortLifecycle() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(GESTOR_ROLE)
                || currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canChangeAnyCohortLifecycle();
    }

    /** @return whether the caller may archive an unassigned cohort */
    public boolean canArchiveAnyCohort() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canArchiveAnyCohort();
    }

    /** @return whether the caller may read any cohort in the organization */
    public boolean canReadAnyCohort() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canReadAnyCohort();
    }

    /** @return whether the caller may replay memberships for the organization */
    public boolean canReplayAnyCohortMemberships() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(GESTOR_ROLE)
                : scopeAuthorization.canReplayAnyCohortMemberships();
    }

    /** @return whether the caller may replay section availability across cohorts */
    public boolean canReplayAnyCohortAvailability() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(GESTOR_ROLE)
                || currentUserProvider.hasRole(ADMIN_ROLE)
                : scopeAuthorization.canReplayAnyCohortAvailability();
    }

    private boolean canWriteAnyCohort() {
        return canManageAnyCohort() || canWriteAnyCohortContent() || canChangeAnyCohortLifecycle();
    }

    /**
     * Checks whether a professor holds an active assignment with write permissions
     * on a Course Cohort. Unlike {@link #getMembership(UUID)}, this does not raise
     * an exception and does not resolve student enrollments.
     * @param cohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @return true when the professor has an active write-capable assignment
     */
    @Transactional(readOnly = true)
    public boolean hasWriteAssignment(UUID cohortId, UUID professorId) {
        return courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(cohortId, professorId, WRITE_ROLES);
    }

    /**
     * Indicates whether a person has any active teaching assignment in the cohort.
     * @param cohortId cohort identifier
     * @param professorId external professor identifier
     * @return true when any active teaching assignment exists
     */
    @Transactional(readOnly = true)
    public boolean hasTeachingAssignment(UUID cohortId, UUID professorId) {
        return courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId).isPresent();
    }

    /**
     * Resolves membership for a target user ID.
     * @param cohortId Course Cohort identifier
     * @param targetUserId Target user identifier
     * @return the resolved membership of the target user
     */
    @Transactional(readOnly = true)
    public CohortMembership getMembershipForUser(UUID cohortId, UUID targetUserId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, "Cohort not found"));

        Optional<CourseCohortProfessor> assignment = courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohort.getId(), targetUserId);
        if (assignment.isPresent()) {
            CohortProfessorRole professorRole = assignment.get().getRole();
            boolean canWrite = WRITE_ROLES.contains(professorRole);
            return new CohortMembership(
                    cohort.getId(), cohort.getStatus(), toMembershipRole(professorRole), true, canWrite);
        }

        Optional<Enrollment> enrollment = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), targetUserId);
        if (enrollment.isPresent() && enrollment.get().getStatus() == EnrollmentStatus.VALIDATED) {
            return new CohortMembership(
                    cohort.getId(), cohort.getStatus(), CohortMembershipRole.STUDENT, true, false);
        }

        return new CohortMembership(cohort.getId(), cohort.getStatus(), null, false, false);
    }

    private CohortMembershipRole toMembershipRole(CohortProfessorRole professorRole) {
        return switch (professorRole) {
            case GESTOR -> CohortMembershipRole.GESTOR;
            case PROFESSOR -> CohortMembershipRole.PROFESSOR;
            case PROFESSOR_READ_ONLY -> CohortMembershipRole.PROFESSOR_READ_ONLY;
        };
    }

}
