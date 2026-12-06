package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Covers the event-driven enrollment agreed with the users team. */
@ExtendWith(MockitoExtension.class)
class StudentRegistrationEnrollerTest {

    /** Invitation code carried by the registration event. */
    private static final String INVITATION_CODE = "UTN-FRC-4K1-2026";

    /** Student number declared when registering. */
    private static final String STUDENT_NUMBER = "78945";

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private StudentRosterRepository studentRosterRepository;

    @Mock
    private EnrollmentEventPublisher enrollmentEvents;

    private StudentRegistrationEnroller enroller;

    /**
     * Builds the enroller with a real RosterClaimResolver over the mocked
     * repository, so the roster rules are exercised end to end.
     */
    @BeforeEach
    void setUp() {
        enroller = new StudentRegistrationEnroller(
                enrollmentRepository,
                courseCohortRepository,
                new RosterClaimResolver(studentRosterRepository),
                enrollmentEvents);
    }

    private CourseCohort activeCohort(UUID cohortId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
        return cohort;
    }

    private StudentRoster freeRosterEntry() {
        StudentRoster entry = new StudentRoster();
        entry.setStudentNumber(STUDENT_NUMBER);
        entry.setActive(true);
        return entry;
    }

    private StudentRegistered registration(UUID userId) {
        return new StudentRegistered(userId, STUDENT_NUMBER, INVITATION_CODE, null);
    }

    private Enrollment persisted(Enrollment enrollment) {
        if (enrollment.getId() == null) {
            enrollment.setId(UUID.randomUUID());
        }
        return enrollment;
    }

    @Test
    void enrollsTheStudentFromTheEventWithoutAnAuthenticatedPrincipal() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.VALIDATED, result.get().getStatus());
        assertEquals(studentId, result.get().getStudentId());
        assertEquals(STUDENT_NUMBER, result.get().getStudentNumber());
        verify(enrollmentEvents).studentEnrolled(result.get());
    }

    @Test
    void ignoresARedeliveredEventInsteadOfFailing() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Enrollment pending = Enrollment.createPendingException(
                activeCohort(cohortId), studentId, STUDENT_NUMBER);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(pending));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isEmpty());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verifyNoInteractions(enrollmentEvents);
    }

    @Test
    void reannouncesAnAlreadyValidatedEnrollmentSoALostEventIsRecovered() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Enrollment validated = persisted(Enrollment.createFromRoster(
                activeCohort(cohortId), studentId, STUDENT_NUMBER));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(validated));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isEmpty());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verify(enrollmentEvents).studentEnrolled(validated);
    }

    @Test
    void rejectsARegistrationWithoutStudentNumber() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> enroller.enroll(new StudentRegistered(UUID.randomUUID(), null, INVITATION_CODE, null)));

        assertTrue(exception.getMessage().contains("studentNumber"));
    }

    @Test
    void fillsTheNumberOnAnExistingEnrollmentWhenARegistrationEventProvidesIt() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Enrollment existing = persisted(Enrollment.createFromRoster(activeCohort(cohortId), studentId, null));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(existing));
        when(enrollmentRepository.save(existing)).thenReturn(existing);

        enroller.enroll(registration(studentId));

        assertEquals(STUDENT_NUMBER, existing.getStudentNumber());
        verify(enrollmentRepository).save(existing);
    }

    @Test
    void normalizesTheCodeOfTheEventBeforeLookingUpTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(new StudentRegistered(
                studentId, STUDENT_NUMBER, " " + INVITATION_CODE.toLowerCase(java.util.Locale.ROOT) + " ", null));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.VALIDATED, result.get().getStatus());
    }

    @Test
    void skipsAnEventWhoseInvitationCodeDoesNotExist() {
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.empty());

        Optional<Enrollment> result = enroller.enroll(registration(UUID.randomUUID()));

        assertTrue(result.isEmpty());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verifyNoInteractions(enrollmentEvents);
    }

    @Test
    void failsWhenTheCourseCohortIsNotActiveSoTheRecordReachesTheDeadLetterTopic() {
        CourseCohort cohort = activeCohort(UUID.randomUUID());
        cohort.setStatus(CohortStatus.ARCHIVED);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(cohort));
        StudentRegistered registration = registration(UUID.randomUUID());

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, () -> enroller.enroll(registration));

        assertTrue(failure.getMessage().contains("is not ACTIVE"));
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verifyNoInteractions(enrollmentEvents);
    }

    @Test
    void leavesThePendingEnrollmentWhenTheStudentNumberBelongsToSomebodyElse() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentRoster taken = freeRosterEntry();
        taken.setStudentId(UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(taken));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.PENDING, result.get().getStatus());
        assertEquals("INVITATION_CODE", result.get().getEnrollmentType());
        assertEquals(STUDENT_NUMBER, result.get().getStudentNumber());
        verify(enrollmentEvents, never()).studentEnrolled(any(Enrollment.class));
        verify(enrollmentEvents).enrollmentRequestPending(result.get());
    }

    @Test
    void enrollsAStudentOutsideTheRosterAsPending() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.PENDING, result.get().getStatus());
        verify(enrollmentEvents, never()).studentEnrolled(any(Enrollment.class));
        verify(enrollmentEvents).enrollmentRequestPending(result.get());
    }

    private Enrollment enrollPendingWithEmail(String email) {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        return enroller.enroll(new StudentRegistered(
                UUID.randomUUID(), STUDENT_NUMBER, INVITATION_CODE, email)).orElseThrow();
    }

    @Test
    void keepsTheTrimmedEmailSoTheProfessorSeesWhoAskedToJoin() {
        Enrollment enrollment = enrollPendingWithEmail("  usuario1@example.com ");

        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
        assertEquals("usuario1@example.com", enrollment.getInstitutionalEmail());
    }

    @Test
    void storesNoEmailWhenUsersSendsABlankOne() {
        assertNull(enrollPendingWithEmail("   ").getInstitutionalEmail());
    }

    @Test
    void dropsAnEmailTooLongForItsColumnInsteadOfLosingTheEnrollment() {
        String tooLong = "a".repeat(Enrollment.MAX_INSTITUTIONAL_EMAIL_LENGTH) + "@frc.utn.edu.ar";

        Enrollment enrollment = enrollPendingWithEmail(tooLong);

        assertNull(enrollment.getInstitutionalEmail());
        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
    }

    @Test
    void doesNotAlertAgainWhenAPendingRegistrationIsRedelivered() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Enrollment pending = Enrollment.createPendingException(
                activeCohort(cohortId), studentId, STUDENT_NUMBER);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(pending));

        enroller.enroll(registration(studentId));

        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verifyNoInteractions(enrollmentEvents);
    }

    @Test
    void rejectsAnEventMissingTheMandatoryFields() {
        StudentRegistered withoutUser =
                new StudentRegistered(null, STUDENT_NUMBER, INVITATION_CODE, null);
        StudentRegistered withoutCode =
                new StudentRegistered(UUID.randomUUID(), STUDENT_NUMBER, "  ", null);

        assertThrows(IllegalArgumentException.class, () -> enroller.enroll(withoutUser));
        assertThrows(IllegalArgumentException.class, () -> enroller.enroll(withoutCode));
        verifyNoInteractions(enrollmentRepository);
    }

    @Test
    void validatesByEmailWhenTheDeclaredNumberDoesNotMatchTheRoster() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository
                .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                        cohortId, "usuario140@example.com"))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(new StudentRegistered(
                studentId, "00078945", INVITATION_CODE, "usuario140@example.com"));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.VALIDATED, result.get().getStatus());
    }

    @Test
    void prefersTheEmailOverTheNumberTypedByTheStudent() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository
                .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                        cohortId, "usuario140@example.com"))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        enroller.enroll(new StudentRegistered(
                studentId, STUDENT_NUMBER, INVITATION_CODE, "usuario140@example.com"));

        verify(studentRosterRepository, never())
                .findByCourseCohortIdAndStudentNumberAndActiveTrue(any(), any());
    }

    @Test
    void fallsBackToTheNumberWhenUsersSendsNoEmail() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository
                .findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(registration(studentId));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.VALIDATED, result.get().getStatus());
        verify(studentRosterRepository, never())
                .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(any(), any());
    }

    @Test
    void staysPendingWhenNeitherTheNumberNorTheEmailIsListed() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository
                .findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(studentRosterRepository
                .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                        cohortId, "usuario51@example.com"))
                .thenReturn(Optional.empty());
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Optional<Enrollment> result = enroller.enroll(new StudentRegistered(
                studentId, STUDENT_NUMBER, INVITATION_CODE, "usuario51@example.com"));

        assertTrue(result.isPresent());
        assertEquals(EnrollmentStatus.PENDING, result.get().getStatus());
    }
}
