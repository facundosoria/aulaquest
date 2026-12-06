package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EnrollmentRequestPending;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Builds the Enrollment integration payload and hands it to Spring, never to
 * Kafka: {@link StudentEnrolledDispatcher} sends it once the transaction
 * commits, so a rollback can no longer activate an account with no Enrollment.
 * Only a validated Enrollment is announced, never a pending or a rejection.
 */
@Service
public class EnrollmentEventPublisher {

    /** Professor roles allowed to resolve a pending Enrollment. */
    private static final List<CohortProfessorRole> RESOLVER_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** User-facing copy of the pending Enrollment alert. */
    private static final String PENDING_DETAILS = "Un alumno solicitó ingresar a tu curso.";

    /** Carries the payload to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /** Finds the professors that must decide on a pending Enrollment. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Tells whether pending Enrollments notify professors at all. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the Enrollment event publisher.
     * @param events Spring application event publisher
     * @param professors persistence for professor assignments
     * @param integrationProperties Kafka settings, including the notification switch
     */
    public EnrollmentEventPublisher(ApplicationEventPublisher events,
                                    CourseCohortProfessorRepository professors,
                                    KafkaIntegrationProperties integrationProperties) {
        this.applicationEvents = events;
        this.professorRepository = professors;
        this.properties = integrationProperties;
    }

    /**
     * Asks Notifications to alert every professor that can resolve a pending
     * Enrollment. One alert per professor, because Courses knows the cohort
     * staff and Notifications does not. Does nothing while the switch is off.
     * Call it once, when the PENDING Enrollment is created: a redelivered
     * registration finds the Enrollment already stored and never gets here.
     * @param enrollment PENDING Enrollment awaiting a decision
     */
    public void enrollmentRequestPending(Enrollment enrollment) {
        if (!properties.isNotifyPendingEnrollments()) {
            return;
        }
        UUID cohortId = enrollment.getCourseCohort().getId();
        professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(cohortId, RESOLVER_ROLES)
                .stream()
                .map(CourseCohortProfessor::getProfessorId)
                .distinct()
                .forEach(professorId -> applicationEvents.publishEvent(
                        new EnrollmentRequestPending(professorId, cohortId, enrollment.getId(),
                                enrollment.getStudentId(), PENDING_DETAILS)));
    }

    /**
     * Announces a validated Enrollment. The payload carries the validation
     * type because ROSTER_MATCH and INVITATION_CODE both enable the account.
     * @param enrollment validated Enrollment
     */
    public void studentEnrolled(Enrollment enrollment) {
        applicationEvents.publishEvent(new StudentEnrolled(
                enrollment.getId(),
                enrollment.getCourseCohort().getId(),
                enrollment.getStudentId(),
                enrollment.getEnrollmentType(),
                toInstant(enrollment.getEnrolledDatetime())));
    }

    /**
     * Announces an audited Enrollment withdrawal. The withdrawal record is
     * used as the source of the reason, actor and timestamp, so the event
     * carries exactly what was persisted in the audit trail.
     * @param withdrawal persisted withdrawal audit record
     */
    public void studentUnenrolled(EnrollmentWithdrawal withdrawal) {
        Enrollment enrollment = withdrawal.getEnrollment();
        applicationEvents.publishEvent(new StudentUnenrolled(
                enrollment.getId(),
                enrollment.getCourseCohort().getId(),
                enrollment.getStudentId(),
                withdrawal.getReason(),
                withdrawal.getPerformedByUser(),
                toInstant(withdrawal.getWithdrawalDatetime())));
    }

    /**
     * Converts a stored wall-clock timestamp into an absolute instant. The
     * value was written by LocalDateTime.now() in this same service, so the
     * system zone is the exact inverse of how it was produced.
     * @param value stored local timestamp, possibly null
     * @return the equivalent instant, or now when the value is missing
     */
    private Instant toInstant(LocalDateTime value) {
        return value == null
                ? Instant.now()
                : value.atZone(ZoneId.systemDefault()).toInstant();
    }
}
