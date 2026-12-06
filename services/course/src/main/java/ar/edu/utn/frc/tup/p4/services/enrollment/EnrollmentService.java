package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateEnrollmentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.InMemoryPagination;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortEnrollmentRules;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.InvitationCodes;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Service holding the student enrollment use cases.
 */
// Las siete dependencias del constructor no entran en las 6 lineas de javadoc
// que admite PMD; documentarlas vale mas que la regla, igual que en EventEnvelope.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Service
public class EnrollmentService {

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Resolves cohort membership and write access for the authenticated user. */
    private final CourseCohortService courseCohortService;

    /** Matches the declared student number against the cohort roster. */
    private final RosterClaimResolver rosterClaimResolver;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Announces a validated enrollment so users can activate the account. */
    private final EnrollmentEventPublisher enrollmentEvents;

    /** Reads the student's own email, which is what the roster is keyed by. */
    private final UsersProfileClient usersProfileClient;

    /** Clock of the institution: "today" for the enrollment period. */
    private final Clock clock;

    /** Deterministic ordering for student enrollments: newest first, then by identifier. */
    private static final Comparator<Enrollment> ENROLLMENT_ORDER = Comparator
            .comparing(Enrollment::getEnrolledDatetime, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Enrollment::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /**
     * @param enrollments persistence for Enrollments
     * @param cohorts persistence for Course Cohorts
     * @param rosterClaims resolves the declared student number
     * @param cohortService resolves cohort membership and write access
     * @param userProvider authenticated user supplier
     * @param events validated enrollment announcer
     * @param profileClient reads the caller's own email from users
     * @param institutionClock clock of the institution (America/Argentina/Cordoba by default), so
     *                         the enrollment period opens and closes on the institution's day and
     *                         not on the server's (UTC in the container)
     */
    public EnrollmentService(EnrollmentRepository enrollments,
                             CourseCohortRepository cohorts,
                             RosterClaimResolver rosterClaims,
                             CourseCohortService cohortService,
                             CurrentUserProvider userProvider,
                             EnrollmentEventPublisher events,
                             UsersProfileClient profileClient,
                             Clock institutionClock) {
        this.enrollmentEvents = events;
        this.enrollmentRepository = enrollments;
        this.courseCohortRepository = cohorts;
        this.rosterClaimResolver = rosterClaims;
        this.courseCohortService = cohortService;
        this.currentUserProvider = userProvider;
        this.usersProfileClient = profileClient;
        this.clock = institutionClock;
    }

    /**
     * Lists a cohort's enrollments, optionally by status, for a GESTOR or an
     * assigned professor (even read-only); an unknown cohort is a generic 403.
     * @param courseCohortId Course Cohort identifier
     * @param status optional enrollment status filter
     * @param pageable pagination parameters
     * @return paginated enrollments of the Course Cohort
     */
    @Transactional(readOnly = true)
    public Page<Enrollment> list(UUID courseCohortId, EnrollmentStatus status, Pageable pageable) {
        CohortMembership membership = courseCohortService.getMembership(courseCohortId);
        if (!membership.isCanRead()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        return enrollmentRepository.findByCourseCohortIdAndStatus(courseCohortId, status, pageable);
    }

    /**
     * Validates a pending Enrollment by professor exception, recording the
     * mandatory reason, the acting professor and the decision timestamp.
     * @param enrollmentId Enrollment identifier
     * @param request decision request carrying the mandatory reason
     * @return the updated Enrollment
     */
    @Transactional
    public Enrollment approveException(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        return resolvePending(enrollmentId, request, true);
    }

    /**
     * Rejects a pending Enrollment request, recording the mandatory reason,
     * the acting professor and the decision timestamp.
     * @param enrollmentId Enrollment identifier
     * @param request decision request carrying the mandatory reason
     * @return the updated Enrollment
     */
    @Transactional
    public Enrollment reject(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        return resolvePending(enrollmentId, request, false);
    }

    private Enrollment resolvePending(UUID enrollmentId,
                                      EnrollmentDecisionRequestDto request,
                                      boolean approve) {
        if (request == null || !StringUtils.hasText(request.getReason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason must not be blank");
        }

        Enrollment enrollment = enrollmentRepository.findByIdAndActiveTrue(enrollmentId)
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_ENROLLMENT_NOT_FOUND, "Enrollment not found"));

        UUID professorId = currentUserProvider.getUserId();
        CohortMembership membership = courseCohortService.getMembership(enrollment.getCourseCohort().getId());
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }

        if (!enrollment.getCourseCohort().isActive()) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_NOT_ACTIVE,
                    "Cannot resolve enrollment for an inactive Course Cohort");
        }

        if (enrollment.getStatus() != EnrollmentStatus.PENDING) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE,
                    "Only a PENDING enrollment can be resolved");
        }

        String reason = request.getReason().trim();
        if (approve) {
            enrollment.approveByException(reason, professorId);
        } else {
            enrollment.reject(reason, professorId);
        }
        Enrollment saved = enrollmentRepository.save(enrollment);
        // Solo la aprobacion habilita la cuenta del alumno: un rechazo no se anuncia.
        if (approve) {
            enrollmentEvents.studentEnrolled(saved);
        }
        return saved;
    }

    /**
     * Enrolls a student into the Course Cohort identified by an invitation code.
     * A student listed in the cohort roster is validated automatically; any
     * other student stays pending until a professor resolves the request.
     *
     * @param request enrollment creation request
     * @return the persisted Enrollment
     */
    @Transactional
    public Enrollment create(CreateEnrollmentRequestDto request) {
        validateRequest(request);

        String invitationCode = InvitationCodes.normalize(request.getInvitationCode());
        CourseCohort cohort = courseCohortRepository.findByInvitationCodeAndActiveTrue(invitationCode)
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_INVITATION_CODE_INVALID,
                        "Invitation code does not match any Course Cohort"));

        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_NOT_ACTIVE,
                    "Course Cohort is not open for enrollment");
        }
        checkEnrollmentRules(cohort);

        // El alumno sale SIEMPRE del principal autenticado, nunca del body:
        // asi nadie puede matricular a otra persona.
        UUID studentId = currentUserProvider.getUserId();
        if (enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), studentId)) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_STUDENT_ALREADY_ENROLLED,
                    "Student already has an active enrollment in this Course Cohort");
        }

        String studentNumber = request.getStudentNumber().trim();
        // The roster API stores the institutional email only, so the
        // student's own email decides the match; the number stays as a
        // fallback when Users cannot tell us the email.
        String institutionalEmail = usersProfileClient.fetchOwnEmail().orElse(null);
        RosterClaimResolver.Resolution resolution = rosterClaimResolver.resolveAndClaim(
                cohort.getId(), studentNumber, institutionalEmail, studentId);
        if (resolution.claim() == RosterClaimResolver.Claim.TAKEN_BY_OTHER) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_STUDENT_NUMBER_TAKEN,
                    "That student number already belongs to another student");
        }

        Enrollment enrollment = resolution.claim() == RosterClaimResolver.Claim.CLAIMED
                ? Enrollment.createFromRoster(cohort, studentId, resolution.studentNumber())
                : Enrollment.createPendingException(cohort, studentId, resolution.studentNumber());

        Enrollment saved = enrollmentRepository.save(enrollment);
        // Una matricula PENDING todavia no valida al alumno, asi que no se anuncia:
        // solo se avisa a los profesores que deben resolverla.
        if (saved.getStatus() == EnrollmentStatus.VALIDATED) {
            enrollmentEvents.studentEnrolled(saved);
        } else if (saved.getStatus() == EnrollmentStatus.PENDING) {
            enrollmentEvents.enrollmentRequestPending(saved);
        }
        return saved;
    }

    /**
     * Rejects the enrollment outside the configured enrollment period or when
     * the cohort has reached its maximum of students.
     * @param cohort Course Cohort the student wants to join
     */
    private void checkEnrollmentRules(CourseCohort cohort) {
        CohortEnrollmentRules rules = CohortEnrollmentRules.from(cohort.getSettings());
        if (!rules.isOpenOn(LocalDate.now(clock))) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_ENROLLMENT_CLOSED,
                    "The enrollment period of the Course Cohort is closed");
        }
        if (rules.maxStudents() != null && rules.isFull(enrollmentRepository
                .countByCourseCohortIdAndStatusInAndActiveTrue(
                        cohort.getId(), CohortEnrollmentRules.PLACE_HOLDING_STATUSES))) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_FULL,
                    "The Course Cohort has reached its maximum of students");
        }
    }

    private void validateRequest(CreateEnrollmentRequestDto request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "request must not be null");
        }
        if (!StringUtils.hasText(request.getInvitationCode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invitationCode must not be blank");
        }
        if (!StringUtils.hasText(request.getStudentNumber())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "studentNumber must not be blank");
        }
    }

    /**
     * Retrieves all active enrollments for the authenticated student.
     *
     * @return list of active enrollments for the current student
     */
    @Transactional(readOnly = true)
    public List<Enrollment> getMyActiveEnrollments() {
        UUID studentId = currentUserProvider.getUserId();
        return enrollmentRepository.findAllByStudentIdAndActiveTrue(studentId).stream()
                .filter(this::isActiveStudentEnrollment)
                .sorted(ENROLLMENT_ORDER)
                .toList();
    }

    /**
     * Retrieves a page of active enrollments for the authenticated student.
     *
     * @param pageable pagination parameters
     * @return page of active enrollments for the current student
     */
    @Transactional(readOnly = true)
    public Page<Enrollment> getMyActiveEnrollments(Pageable pageable) {
        List<Enrollment> all = getMyActiveEnrollments();
        return InMemoryPagination.paginate(all, pageable);
    }

    /**
     * Lists the active enrollments of a student for service callers. Unlike the
     * self-service listing, it keeps every status so the consumer decides what to
     * filter, and it never relies on the authenticated principal.
     *
     * @param studentId external student identifier
     * @return list of active enrollments of the student
     */
    @Transactional(readOnly = true)
    public List<Enrollment> getEnrollmentsForStudent(UUID studentId) {
        if (studentId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "student_id is required");
        }
        return enrollmentRepository.findAllByStudentIdAndActiveTrue(studentId);
    }

    private boolean isActiveStudentEnrollment(Enrollment enrollment) {
        return enrollment.getStatus() == EnrollmentStatus.VALIDATED
                || enrollment.getStatus() == EnrollmentStatus.PENDING;
    }
}
