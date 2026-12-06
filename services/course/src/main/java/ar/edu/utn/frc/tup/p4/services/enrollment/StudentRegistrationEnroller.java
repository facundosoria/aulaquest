package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.InvitationCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * Enrolls a student announced by the users service. Kept apart from the HTTP
 * use cases because the student comes from the event and not from the
 * principal: no person is authenticated behind a Kafka consumer, and the
 * account stays blocked by the gateway until this enrollment activates it.
 */
@Service
public class StudentRegistrationEnroller {

    /** Records registrations that cannot be turned into an Enrollment. */
    private static final Logger LOG = LoggerFactory.getLogger(StudentRegistrationEnroller.class);

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Matches the declared student number against the cohort roster. */
    private final RosterClaimResolver rosterClaimResolver;

    /** Announces a validated enrollment so users can activate the account. */
    private final EnrollmentEventPublisher enrollmentEvents;

    /**
     * Creates the registration enroller.
     * @param enrollments persistence for Enrollments
     * @param cohorts persistence for Course Cohorts
     * @param rosterClaims resolves the declared student number
     * @param events validated enrollment announcer
     */
    public StudentRegistrationEnroller(EnrollmentRepository enrollments,
                                       CourseCohortRepository cohorts,
                                       RosterClaimResolver rosterClaims,
                                       EnrollmentEventPublisher events) {
        this.enrollmentRepository = enrollments;
        this.courseCohortRepository = cohorts;
        this.rosterClaimResolver = rosterClaims;
        this.enrollmentEvents = events;
    }

    /**
     * Enrolls the announced student. An unknown code is logged and skipped; a
     * cohort that is not ACTIVE throws, so the record ends in the dead letter.
     * @param registration student announced by the users service
     * @return the Enrollment when one was created, empty when skipped
     */
    @Transactional
    public Optional<Enrollment> enroll(StudentRegistered registration) {
        validate(registration);

        Optional<CourseCohort> found = courseCohortRepository
                .findByInvitationCodeAndActiveTrue(InvitationCodes.normalize(registration.invitationCode()));
        if (found.isEmpty()) {
            LOG.warn("Skipping registration of student {}: unknown invitation code",
                    registration.userId());
            return Optional.empty();
        }

        CourseCohort cohort = found.get();
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            // Se lanza en vez de descartar: asi el consumer reintenta y, si sigue igual,
            // el mensaje queda en el DLT para reprocesarlo. Descartarlo dejaba al alumno
            // esperando sin matricula ni rastro que un profesor o un operador pudieran ver.
            throw new IllegalStateException("Cannot enroll student " + registration.userId()
                    + ": Course Cohort " + cohort.getId() + " is not ACTIVE");
        }

        UUID studentId = registration.userId();
        String studentNumber = registration.studentNumber().trim();
        Optional<Enrollment> existing = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), studentId);
        if (existing.isPresent()) {
            Enrollment enrollment = existing.get();
            if (!StringUtils.hasText(enrollment.getStudentNumber()) && StringUtils.hasText(studentNumber)) {
                enrollment.setStudentNumber(studentNumber);
                enrollment = enrollmentRepository.save(enrollment);
            }
            republish(enrollment);
            return Optional.empty();
        }

        return Optional.of(persist(cohort, studentId, studentNumber,
                registration.institutionalEmail()));
    }

    /**
     * Re-announces an Enrollment that is already validated. A redelivery is
     * the only chance to recover a STUDENT_ENROLLED that never reached the
     * broker, and announcing it twice is harmless for the users service.
     * @param existing Enrollment already stored for this student
     */
    private void republish(Enrollment existing) {
        if (existing.getStatus() == EnrollmentStatus.VALIDATED) {
            LOG.info("Re-announcing enrollment {} on a redelivered registration",
                    existing.getId());
            enrollmentEvents.studentEnrolled(existing);
        }
    }

    /**
     * Stores the Enrollment and announces it when the student is validated.
     * @param cohort Course Cohort the student registered for
     * @param studentId student announced by the users service
     * @param studentNumber student number declared when registering
     * @param institutionalEmail email known by users, may be absent
     * @return the persisted Enrollment
     */
    private Enrollment persist(CourseCohort cohort, UUID studentId, String studentNumber,
                               String institutionalEmail) {
        RosterClaimResolver.Resolution resolution = rosterClaimResolver.resolveAndClaim(
                cohort.getId(), studentNumber, institutionalEmail, studentId);
        if (resolution.claim() == RosterClaimResolver.Claim.TAKEN_BY_OTHER) {
            // No se descarta: un legajo ajeno es un caso real que un profesor debe mirar.
            LOG.warn("Student {} declared a student number owned by another student in cohort {}",
                    studentId, cohort.getId());
        }

        Enrollment enrollment = resolution.claim() == RosterClaimResolver.Claim.CLAIMED
                ? Enrollment.createFromRoster(cohort, studentId, resolution.studentNumber())
                : Enrollment.createPendingException(cohort, studentId, resolution.studentNumber());

        enrollment.setInstitutionalEmail(storableEmail(institutionalEmail));

        Enrollment saved = enrollmentRepository.save(enrollment);
        if (saved.getStatus() == EnrollmentStatus.VALIDATED) {
            enrollmentEvents.studentEnrolled(saved);
        } else if (saved.getStatus() == EnrollmentStatus.PENDING) {
            enrollmentEvents.enrollmentRequestPending(saved);
        }
        return saved;
    }

    /**
     * Keeps the email only when it fits its column: an address the database
     * would reject must not roll back the whole enrollment, so it is dropped.
     * @param institutionalEmail email reported by users, may be absent
     * @return the trimmed email, or null when absent, blank or too long
     */
    private String storableEmail(String institutionalEmail) {
        if (!StringUtils.hasText(institutionalEmail)) {
            return null;
        }
        String email = institutionalEmail.trim();
        return email.length() <= Enrollment.MAX_INSTITUTIONAL_EMAIL_LENGTH ? email : null;
    }

    private void validate(StudentRegistered registration) {
        if (registration == null) {
            throw new IllegalArgumentException("Registration event payload is required");
        }
        if (registration.userId() == null) {
            throw new IllegalArgumentException("Registration event requires userId");
        }
        if (!StringUtils.hasText(registration.invitationCode())) {
            throw new IllegalArgumentException("Registration event requires invitationCode");
        }
        if (!StringUtils.hasText(registration.studentNumber())) {
            throw new IllegalArgumentException("Registration event requires studentNumber");
        }
    }

}
