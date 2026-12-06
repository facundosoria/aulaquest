package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentWithdrawalServiceTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private EnrollmentWithdrawalRepository withdrawalRepository;

    @Mock
    private CourseCohortService courseCohortService;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private EnrollmentEventPublisher enrollmentEvents;

    @Mock
    private StudentRosterRepository studentRosterRepository;

    private EnrollmentWithdrawalService withdrawalService;

    @BeforeEach
    void setUp() {
        withdrawalService = new EnrollmentWithdrawalService(
                enrollmentRepository, withdrawalRepository, courseCohortService, currentUserProvider,
                enrollmentEvents, studentRosterRepository);
    }

    private Enrollment validatedEnrollment(UUID cohortId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
        Enrollment enrollment = Enrollment.createFromRoster(cohort, UUID.randomUUID(), "12345");
        enrollment.setId(UUID.randomUUID());
        return enrollment;
    }

    private EnrollmentDecisionRequestDto reason(String text) {
        EnrollmentDecisionRequestDto request = new EnrollmentDecisionRequestDto();
        request.setReason(text);
        return request;
    }

    private void membershipFor(UUID cohortId, CohortMembershipRole role, boolean canWrite) {
        when(courseCohortService.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, role, true, canWrite));
    }

    @Test
    void withdrawsAnActiveEnrollmentAndRecordsWhoWhenAndWhy() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR, true);
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> call.getArgument(0));

        Enrollment withdrawn = withdrawalService.withdraw(enrollment.getId(), reason("  Abandono  "));

        assertFalse(withdrawn.isActive());
        assertEquals(professorId, withdrawn.getLastUpdatedUser());
        ArgumentCaptor<EnrollmentWithdrawal> captor = ArgumentCaptor.forClass(EnrollmentWithdrawal.class);
        verify(withdrawalRepository).save(captor.capture());
        EnrollmentWithdrawal record = captor.getValue();
        assertEquals(enrollment, record.getEnrollment());
        assertEquals("Abandono", record.getReason());
        assertEquals(professorId, record.getPerformedByUser());
        assertNotNull(record.getWithdrawalDatetime());
        verify(enrollmentEvents).studentUnenrolled(record);
    }

    @Test
    void allowsWithdrawingPendingEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        enrollment.setStatus(EnrollmentStatus.PENDING);
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR, true);
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> call.getArgument(0));

        Enrollment withdrawn = withdrawalService.withdraw(enrollment.getId(), reason("Baja de pendiente"));

        assertFalse(withdrawn.isActive());
        assertEquals(professorId, withdrawn.getLastUpdatedUser());
        verify(withdrawalRepository).save(any(EnrollmentWithdrawal.class));
        verify(enrollmentEvents).studentUnenrolled(any(EnrollmentWithdrawal.class));
    }

    @Test
    void letsAGestorWithdrawWithoutBeingAssignedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.GESTOR, true);
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> call.getArgument(0));

        withdrawalService.withdraw(enrollment.getId(), reason("Baja administrativa"));

        ArgumentCaptor<EnrollmentWithdrawal> captor = ArgumentCaptor.forClass(EnrollmentWithdrawal.class);
        verify(withdrawalRepository).save(captor.capture());
        assertEquals(gestorId, captor.getValue().getPerformedByUser());
    }

    @Test
    void rejectsAReadOnlyProfessor() {
        UUID cohortId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> withdrawalService.withdraw(enrollment.getId(), reason("Motivo")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
        verifyNoInteractions(withdrawalRepository, enrollmentEvents);
    }

    @Test
    void rejectsABlankReason() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> withdrawalService.withdraw(UUID.randomUUID(), reason("   ")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(enrollmentRepository, withdrawalRepository, enrollmentEvents);
    }

    @Test
    void rejectsANullRequest() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> withdrawalService.withdraw(UUID.randomUUID(), null));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsAnEnrollmentThatDoesNotExist() {
        UUID enrollmentId = UUID.randomUUID();
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.empty());
        when(studentRosterRepository.findById(enrollmentId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> withdrawalService.withdraw(enrollmentId, reason("Motivo")));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_ENROLLMENT_NOT_FOUND, ((CourseException) exception).getCode());
    }

    @Test
    void rejectsAnEnrollmentAlreadyWithdrawn() {
        UUID cohortId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        enrollment.deactivate();
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> withdrawalService.withdraw(enrollment.getId(), reason("Motivo")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verifyNoInteractions(withdrawalRepository, enrollmentEvents);
    }

    @Test
    void reactivatesWithdrawnEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = validatedEnrollment(cohortId);
        enrollment.deactivate();
        when(enrollmentRepository.findById(enrollment.getId())).thenReturn(Optional.of(enrollment));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR, true);
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> call.getArgument(0));

        Enrollment reactivated = withdrawalService.reactivate(enrollment.getId());

        assertTrue(reactivated.isActive());
        assertEquals(professorId, reactivated.getLastUpdatedUser());
        verify(enrollmentEvents).studentEnrolled(reactivated);
    }

    @Test
    void withdrawsAndReactivatesStudentRosterPending() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);

        StudentRoster roster = StudentRoster.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .institutionalEmail("usuario59@example.com")
                .active(true)
                .build();

        when(enrollmentRepository.findById(roster.getId())).thenReturn(Optional.empty());
        when(studentRosterRepository.findById(roster.getId())).thenReturn(Optional.of(roster));
        membershipFor(cohortId, CohortMembershipRole.PROFESSOR, true);
        when(currentUserProvider.getUserId()).thenReturn(professorId);

        Enrollment withdrawnRoster = withdrawalService.withdraw(roster.getId(), reason("Baja roster"));
        assertFalse(withdrawnRoster.isActive());
        assertFalse(roster.isActive());

        Enrollment reactivatedRoster = withdrawalService.reactivate(roster.getId());
        assertTrue(reactivatedRoster.isActive());
        assertTrue(roster.isActive());
    }
}
