package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EnrollmentRequestPending;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies the payload handed to Spring before the commit fires the send. */
@ExtendWith(MockitoExtension.class)
class EnrollmentEventPublisherTest {

    /** Student number declared when enrolling. */
    private static final String STUDENT_NUMBER = "78945";

    /** Receives the payload that the dispatcher later sends to Kafka. */
    @Mock
    private ApplicationEventPublisher applicationEvents;

    /** Finds the professors of the cohort. */
    @Mock
    private CourseCohortProfessorRepository professorRepository;

    private KafkaIntegrationProperties properties;

    private EnrollmentEventPublisher publisher;

    @BeforeEach
    void setUp() {
        properties = new KafkaIntegrationProperties();
        publisher = new EnrollmentEventPublisher(applicationEvents, professorRepository, properties);
    }

    private CourseCohortProfessor assignment(CourseCohort cohort, UUID professorId,
                                             CohortProfessorRole role) {
        return new CourseCohortProfessor(cohort, professorId, role);
    }

    private Enrollment validatedEnrollment(UUID enrollmentId, UUID cohortId, UUID studentId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        Enrollment enrollment = Enrollment.createFromRoster(cohort, studentId, STUDENT_NUMBER);
        enrollment.setId(enrollmentId);
        return enrollment;
    }

    @Test
    void carriesTheFiveFieldsUsersNeedsToActivateTheAccount() {
        UUID enrollmentId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LocalDateTime enrolledAt = LocalDateTime.of(2026, 9, 27, 10, 30);
        Enrollment enrollment = validatedEnrollment(enrollmentId, cohortId, studentId);
        enrollment.setEnrolledDatetime(enrolledAt);

        publisher.studentEnrolled(enrollment);

        ArgumentCaptor<StudentEnrolled> captor = ArgumentCaptor.forClass(StudentEnrolled.class);
        verify(applicationEvents).publishEvent(captor.capture());
        StudentEnrolled payload = captor.getValue();
        assertEquals(enrollmentId, payload.enrollmentId());
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(studentId, payload.studentId());
        assertEquals("ROSTER_MATCH", payload.validationType());
        assertEquals(enrolledAt.atZone(ZoneId.systemDefault()).toInstant(), payload.enrolledAt());
    }

    @Test
    void fallsBackToNowWhenTheEnrollmentHasNoTimestampYet() {
        Enrollment enrollment = validatedEnrollment(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        enrollment.setEnrolledDatetime(null);

        publisher.studentEnrolled(enrollment);

        ArgumentCaptor<StudentEnrolled> captor = ArgumentCaptor.forClass(StudentEnrolled.class);
        verify(applicationEvents).publishEvent(captor.capture());
        assertEquals(true, captor.getValue().enrolledAt() != null);
    }

    @Test
    void carriesTheAuditedWithdrawalFields() {
        UUID enrollmentId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(enrollmentId, cohortId, studentId);
        EnrollmentWithdrawal withdrawal = new EnrollmentWithdrawal(enrollment, "Abandono", actorId);

        publisher.studentUnenrolled(withdrawal);

        ArgumentCaptor<StudentUnenrolled> captor = ArgumentCaptor.forClass(StudentUnenrolled.class);
        verify(applicationEvents).publishEvent(captor.capture());
        StudentUnenrolled payload = captor.getValue();
        assertEquals(enrollmentId, payload.enrollmentId());
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(studentId, payload.studentId());
        assertEquals("Abandono", payload.reason());
        assertEquals(actorId, payload.performedByUserId());
        assertEquals(withdrawal.getWithdrawalDatetime().atZone(ZoneId.systemDefault()).toInstant(),
                payload.unenrolledAt());
    }

    @Test
    void alertsEachProfessorWhoCanResolveAPendingEnrollment() {
        properties.setNotifyPendingEnrollments(true);
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID firstProfessor = UUID.randomUUID();
        UUID secondProfessor = UUID.randomUUID();
        Enrollment pending = pendingEnrollment(cohortId, studentId);
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(
                eq(cohortId), anyCollection()))
                .thenReturn(List.of(
                        assignment(pending.getCourseCohort(), firstProfessor, CohortProfessorRole.GESTOR),
                        assignment(pending.getCourseCohort(), secondProfessor, CohortProfessorRole.PROFESSOR)));

        publisher.enrollmentRequestPending(pending);

        ArgumentCaptor<EnrollmentRequestPending> captor =
                ArgumentCaptor.forClass(EnrollmentRequestPending.class);
        verify(applicationEvents, times(2)).publishEvent(captor.capture());
        assertEquals(List.of(firstProfessor, secondProfessor),
                captor.getAllValues().stream().map(EnrollmentRequestPending::recipientId).toList());
        EnrollmentRequestPending first = captor.getAllValues().get(0);
        assertEquals(cohortId, first.courseCohortId());
        assertEquals(pending.getId(), first.enrollmentId());
        assertEquals(studentId, first.requestedByStudentId());
        assertEquals("Un alumno solicitó ingresar a tu curso.", first.details());
    }

    @Test
    void neverAsksForTheReadOnlyProfessors() {
        properties.setNotifyPendingEnrollments(true);
        UUID cohortId = UUID.randomUUID();

        publisher.enrollmentRequestPending(pendingEnrollment(cohortId, UUID.randomUUID()));

        ArgumentCaptor<Collection<CohortProfessorRole>> roles = ArgumentCaptor.forClass(Collection.class);
        verify(professorRepository).findByCourseCohortIdAndRoleInAndActiveTrue(
                eq(cohortId), roles.capture());
        assertEquals(true, roles.getValue().containsAll(
                List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR)));
        assertEquals(false, roles.getValue().contains(CohortProfessorRole.PROFESSOR_READ_ONLY));
    }

    @Test
    void doesNothingWhileTheNotificationSwitchIsOff() {
        publisher.enrollmentRequestPending(
                pendingEnrollment(UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(professorRepository, applicationEvents);
    }

    @Test
    void sendsNothingWhenTheCohortHasNoProfessorToAlert() {
        properties.setNotifyPendingEnrollments(true);

        publisher.enrollmentRequestPending(
                pendingEnrollment(UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(applicationEvents);
    }

    private Enrollment pendingEnrollment(UUID cohortId, UUID studentId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        Enrollment enrollment = Enrollment.createPendingException(cohort, studentId, STUDENT_NUMBER);
        enrollment.setId(UUID.randomUUID());
        return enrollment;
    }
}
