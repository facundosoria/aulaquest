package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.ArchivedCohortGuard;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortEnrollmentRules;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Service for audited Enrollment withdrawal and reactivation use cases (US-10).
 */
@Service
public class EnrollmentWithdrawalService {

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence repository for the withdrawal records. */
    private final EnrollmentWithdrawalRepository withdrawalRepository;

    /** Resolves cohort membership and write access for the authenticated user. */
    private final CourseCohortService courseCohortService;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Publishes integration events after the enclosing transaction commits. */
    private final EnrollmentEventPublisher enrollmentEvents;

    /** Persistence repository for Course Cohort student roster entries. */
    private final StudentRosterRepository studentRosterRepository;

    // Package-private constructor: Spring injects dependencies.
    EnrollmentWithdrawalService(EnrollmentRepository enrollments,
                                       EnrollmentWithdrawalRepository withdrawals,
                                       CourseCohortService cohortService,
                                       CurrentUserProvider userProvider,
                                       EnrollmentEventPublisher events,
                                       StudentRosterRepository rosters) {
        this.enrollmentRepository = enrollments;
        this.withdrawalRepository = withdrawals;
        this.courseCohortService = cohortService;
        this.currentUserProvider = userProvider;
        this.enrollmentEvents = events;
        this.studentRosterRepository = rosters;
    }

    /**
     * Withdraws an active Enrollment or deactivates a pending roster entry.
     * Requires write permission on the cohort (GESTOR or PROFESSOR).
     * @param enrollmentId Enrollment or pending roster entry identifier
     * @param request request carrying the mandatory reason
     * @return the withdrawn Enrollment or synthetic entry
     */
    @Transactional
    public Enrollment withdraw(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        if (request == null || !StringUtils.hasText(request.getReason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason must not be blank");
        }

        Optional<Enrollment> enrollmentOpt = enrollmentRepository.findById(enrollmentId);
        if (enrollmentOpt.isPresent()) {
            return withdrawEnrollmentEntity(enrollmentOpt.get(), request.getReason().trim());
        }

        // If not found in enrollment, check if it is a pending student_roster entry
        Optional<StudentRoster> rosterOpt = studentRosterRepository.findById(enrollmentId);
        if (rosterOpt.isPresent()) {
            return withdrawRosterEntity(rosterOpt.get());
        }

        throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_ENROLLMENT_NOT_FOUND,
                "Enrollment not found");
    }

    private Enrollment withdrawEnrollmentEntity(Enrollment enrollment, String reason) {
        CohortMembership membership = courseCohortService.getMembership(enrollment.getCourseCohort().getId());
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        ArchivedCohortGuard.assertNotArchived(enrollment.getCourseCohort());

        if (!enrollment.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE, "Enrollment is already withdrawn");
        }

        if (enrollment.getStatus() != EnrollmentStatus.VALIDATED && enrollment.getStatus() != EnrollmentStatus.PENDING) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE,
                    "Only a VALIDATED or PENDING enrollment can be withdrawn");
        }

        UUID actorId = currentUserProvider.getUserId();
        enrollment.withdraw(actorId);
        Enrollment saved = enrollmentRepository.save(enrollment);
        EnrollmentWithdrawal withdrawal = new EnrollmentWithdrawal(
                saved, reason, actorId);
        withdrawalRepository.save(withdrawal);
        enrollmentEvents.studentUnenrolled(withdrawal);
        return saved;
    }

    private Enrollment withdrawRosterEntity(StudentRoster roster) {
        CohortMembership membership = courseCohortService.getMembership(roster.getCourseCohort().getId());
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        ArchivedCohortGuard.assertNotArchived(roster.getCourseCohort());

        if (!roster.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE, "Enrollment is already withdrawn");
        }

        UUID actorId = currentUserProvider.getUserId();
        roster.setActive(false);
        roster.setLastUpdatedUser(actorId);
        roster.setLastUpdatedDatetime(LocalDateTime.now());
        studentRosterRepository.save(roster);

        return Enrollment.builder()
                .id(roster.getId())
                .courseCohort(roster.getCourseCohort())
                .status(EnrollmentStatus.PENDING)
                .studentNumber(roster.getStudentNumber())
                .institutionalEmail(roster.getInstitutionalEmail())
                .active(false)
                .lastUpdatedUser(actorId)
                .lastUpdatedDatetime(LocalDateTime.now())
                .build();
    }

    /**
     * Reactivates a previously withdrawn Enrollment or pending roster entry.
     * Requires write permission on the cohort (GESTOR or PROFESSOR).
     * @param enrollmentId Enrollment or roster entry identifier
     * @return the reactivated Enrollment
     */
    @Transactional
    public Enrollment reactivate(UUID enrollmentId) {
        Optional<Enrollment> enrollmentOpt = enrollmentRepository.findById(enrollmentId);
        if (enrollmentOpt.isPresent()) {
            return reactivateEnrollmentEntity(enrollmentOpt.get());
        }

        Optional<StudentRoster> rosterOpt = studentRosterRepository.findById(enrollmentId);
        if (rosterOpt.isPresent()) {
            return reactivateRosterEntity(rosterOpt.get());
        }

        throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_ENROLLMENT_NOT_FOUND,
                "Enrollment not found");
    }

    private Enrollment reactivateEnrollmentEntity(Enrollment enrollment) {
        CohortMembership membership = courseCohortService.getMembership(enrollment.getCourseCohort().getId());
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        ArchivedCohortGuard.assertNotArchived(enrollment.getCourseCohort());

        if (enrollment.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE, "Enrollment is already active");
        }

        if (enrollment.getStudentId() != null
                && enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(
                        enrollment.getCourseCohort().getId(), enrollment.getStudentId())) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_STUDENT_ALREADY_ENROLLED,
                    "Student already has an active enrollment in this cohort");
        }
        assertHasPlace(enrollment);

        UUID actorId = currentUserProvider.getUserId();
        enrollment.setActive(true);
        enrollment.setLastUpdatedUser(actorId);
        enrollment.setLastUpdatedDatetime(LocalDateTime.now());
        Enrollment saved = enrollmentRepository.save(enrollment);

        if (saved.getStatus() == EnrollmentStatus.VALIDATED) {
            enrollmentEvents.studentEnrolled(saved);
        }
        return saved;
    }

    /**
     * Reactivating an enrollment takes a place, so a full cohort rejects it.
     * The enrollment period is not checked: a professor may bring a student
     * back after it closed, as with a manual approval.
     * @param enrollment withdrawn enrollment about to be reactivated
     */
    private void assertHasPlace(Enrollment enrollment) {
        CohortEnrollmentRules rules = CohortEnrollmentRules.from(enrollment.getCourseCohort().getSettings());
        if (rules.maxStudents() != null && rules.isFull(enrollmentRepository
                .countByCourseCohortIdAndStatusInAndActiveTrue(
                        enrollment.getCourseCohort().getId(), CohortEnrollmentRules.PLACE_HOLDING_STATUSES))) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_FULL,
                    "The Course Cohort has reached its maximum of students");
        }
    }

    private Enrollment reactivateRosterEntity(StudentRoster roster) {
        CohortMembership membership = courseCohortService.getMembership(roster.getCourseCohort().getId());
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        ArchivedCohortGuard.assertNotArchived(roster.getCourseCohort());

        if (roster.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE, "Enrollment is already active");
        }

        if (roster.getInstitutionalEmail() != null
                && studentRosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                        roster.getCourseCohort().getId(), roster.getInstitutionalEmail())) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_STUDENT_ALREADY_ENROLLED,
                    "Roster entry already has an active email in this cohort");
        }

        UUID actorId = currentUserProvider.getUserId();
        roster.setActive(true);
        roster.setLastUpdatedUser(actorId);
        roster.setLastUpdatedDatetime(LocalDateTime.now());
        studentRosterRepository.save(roster);

        return Enrollment.builder()
                .id(roster.getId())
                .courseCohort(roster.getCourseCohort())
                .status(EnrollmentStatus.PENDING)
                .studentNumber(roster.getStudentNumber())
                .institutionalEmail(roster.getInstitutionalEmail())
                .active(true)
                .lastUpdatedUser(actorId)
                .lastUpdatedDatetime(LocalDateTime.now())
                .build();
    }
}
