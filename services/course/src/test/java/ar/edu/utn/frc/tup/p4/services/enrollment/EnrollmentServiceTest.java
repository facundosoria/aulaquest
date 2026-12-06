package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CreateEnrollmentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortEnrollmentRules;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import ar.edu.utn.frc.tup.p4.mappers.EnrollmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentServiceTest {

    private static final String INVITATION_CODE = "UTN-FRC-4K1-2026";

    private static final String STUDENT_NUMBER = "78945";

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private StudentRosterRepository studentRosterRepository;

    @Mock
    private CourseCohortService courseCohortService;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private EnrollmentEventPublisher eventPublisher;

    @Mock
    private UsersProfileClient usersProfileClient;

    private EnrollmentService enrollmentService;

    /**
     * Builds the service with a real RosterClaimResolver over the mocked
     * repository, so the roster rules stay covered from this side too.
     */
    @BeforeEach
    void setUp() {
        enrollmentService = new EnrollmentService(
                enrollmentRepository,
                courseCohortRepository,
                new RosterClaimResolver(studentRosterRepository),
                courseCohortService,
                currentUserProvider,
                eventPublisher,
                usersProfileClient,
                java.time.Clock.systemDefaultZone());
    }

    /**
     * Mimics what the database does on save: @GeneratedValue assigns the id,
     * and the published event uses it as the Kafka message key.
     * @param enrollment enrollment handed to the repository
     * @return the same enrollment, now carrying an identifier
     */
    private Enrollment persisted(Enrollment enrollment) {
        if (enrollment.getId() == null) {
            enrollment.setId(UUID.randomUUID());
        }
        return enrollment;
    }

    private CourseCohort activeCohort(UUID cohortId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
        return cohort;
    }

    private CreateEnrollmentRequestDto request() {
        CreateEnrollmentRequestDto request = new CreateEnrollmentRequestDto();
        request.setInvitationCode(INVITATION_CODE);
        request.setStudentNumber(STUDENT_NUMBER);
        return request;
    }

    @Test
    void enrollsAStudentListedInTheRosterAsValidated() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(cohort));
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertNotNull(enrollment);
        assertEquals(EnrollmentStatus.VALIDATED, enrollment.getStatus());
        assertEquals("ROSTER_MATCH", enrollment.getEnrollmentType());
        assertEquals(studentId, enrollment.getStudentId());
        assertEquals(STUDENT_NUMBER, enrollment.getStudentNumber());
        assertEquals(cohort, enrollment.getCourseCohort());
        assertTrue(enrollment.isActive());
    }

    @Test
    void validatesAStudentWhoseRosterEntryHasOnlyTheInstitutionalEmail() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentRoster emailOnly = StudentRoster.builder()
                .id(UUID.randomUUID())
                .institutionalEmail("usuario25@example.com")
                .active(true)
                .build();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(usersProfileClient.fetchOwnEmail()).thenReturn(Optional.of("usuario25@example.com"));
        when(studentRosterRepository.findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                cohortId, "usuario25@example.com")).thenReturn(Optional.of(emailOnly));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.VALIDATED, enrollment.getStatus());
        assertEquals("ROSTER_MATCH", enrollment.getEnrollmentType());
        assertEquals(studentId, emailOnly.getStudentId());
    }

    @Test
    void keepsAStudentPendingWhenUsersDoesNotTellTheEmailAndTheNumberIsNotListed() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(usersProfileClient.fetchOwnEmail()).thenReturn(Optional.empty());
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        assertEquals(EnrollmentStatus.PENDING, enrollmentService.create(request()).getStatus());
    }

    @Test
    void keepsAStudentOutsideTheRosterAsPending() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
        assertEquals("INVITATION_CODE", enrollment.getEnrollmentType());
        assertEquals(STUDENT_NUMBER, enrollment.getStudentNumber());
    }

    @Test
    void rejectsAnInvitationCodeThatDoesNotExist() {
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsACohortThatIsNotOpenForEnrollment() {
        CourseCohort draftCohort = activeCohort(UUID.randomUUID());
        draftCohort.setStatus(CohortStatus.DRAFT);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(draftCohort));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsAnEnrollmentOutsideTheEnrollmentPeriod() {
        CourseCohort cohort = activeCohort(UUID.randomUUID());
        cohort.setSettings(Map.of(CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY,
                LocalDate.now().minusDays(1).toString()));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(cohort));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsAnEnrollmentWhenTheCohortIsFull() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        cohort.setSettings(Map.of(CohortEnrollmentRules.MAX_STUDENTS_KEY, 2));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(cohort));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                cohortId, CohortEnrollmentRules.PLACE_HOLDING_STATUSES)).thenReturn(2L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void enrollsInsideThePeriodWhileThereArePlacesLeft() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = activeCohort(cohortId);
        cohort.setSettings(Map.of(
                CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY, LocalDate.now().toString(),
                CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY, LocalDate.now().toString(),
                CohortEnrollmentRules.MAX_STUDENTS_KEY, 2));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(cohort));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                cohortId, CohortEnrollmentRules.PLACE_HOLDING_STATUSES)).thenReturn(1L);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> call.getArgument(0));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
    }

    @Test
    void rejectsAnArchivedCohort() {
        CourseCohort archivedCohort = activeCohort(UUID.randomUUID());
        archivedCohort.setStatus(CohortStatus.ARCHIVED);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(archivedCohort));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    void rejectsAStudentThatAlreadyHasAnActiveEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsARequestWithoutInvitationCode() {
        CreateEnrollmentRequestDto request = request();
        request.setInvitationCode("  ");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsARequestWithoutStudentNumber() {
        CreateEnrollmentRequestDto request = request();
        request.setStudentNumber("  ");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void enrollsTheAuthenticatedStudentAndNeverSomebodyElse() {
        UUID cohortId = UUID.randomUUID();
        UUID authenticatedStudent = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(currentUserProvider.getUserId()).thenReturn(authenticatedStudent);
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, authenticatedStudent))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(freeRosterEntry()));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(authenticatedStudent, enrollment.getStudentId());
        assertEquals(authenticatedStudent, enrollment.getCreatedUser());
        assertEquals(authenticatedStudent, enrollment.getLastUpdatedUser());
    }

    private Enrollment pendingEnrollment(UUID cohortId) {
        CourseCohort cohort = activeCohort(cohortId);
        Enrollment enrollment = new Enrollment(cohort, UUID.randomUUID(),
                "INVITATION_CODE", EnrollmentStatus.PENDING, UUID.randomUUID());
        enrollment.setId(UUID.randomUUID());
        return enrollment;
    }

    private EnrollmentDecisionRequestDto decision(String reason) {
        EnrollmentDecisionRequestDto request = new EnrollmentDecisionRequestDto();
        request.setReason(reason);
        return request;
    }

    @Test
    void listsEnrollmentsForAMemberWithReadAccess() {
        UUID cohortId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 20);
        Page<Enrollment> page = new PageImpl<>(List.of(pendingEnrollment(cohortId)));
        when(courseCohortService.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, false));
        when(enrollmentRepository.findByCourseCohortIdAndStatus(cohortId, EnrollmentStatus.PENDING, pageable))
                .thenReturn(page);

        Page<Enrollment> result = enrollmentService.list(cohortId, EnrollmentStatus.PENDING, pageable);

        assertEquals(page, result);
    }

    @Test
    void rejectsListingForAUserWithoutReadAccess() {
        UUID cohortId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 20);
        when(courseCohortService.getMembership(cohortId))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "User lacks sufficient permissions"));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.list(cohortId, null, pageable));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(enrollmentRepository);
    }

    private void allowWriteFor(UUID cohortId, UUID professorId, boolean allowed) {
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(courseCohortService.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR, true, allowed));
    }

    @Test
    void approvesAPendingEnrollmentWithAJustification() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment approved = enrollmentService.approveException(
                enrollment.getId(), decision("  Cambio de comision autorizado  "));

        assertEquals(EnrollmentStatus.VALIDATED, approved.getStatus());
        assertEquals("MANUAL_TEACHER", approved.getEnrollmentType());
        assertEquals("Cambio de comision autorizado", approved.getDecisionReason());
        assertEquals(professorId, approved.getLastUpdatedUser());
        assertNotNull(approved.getLastUpdatedDatetime());
        verify(eventPublisher).studentEnrolled(approved);
    }

    @Test
    void rejectsAnApprovalWithoutReason() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(UUID.randomUUID(), decision("   ")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsAnApprovalWithANullRequest() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(UUID.randomUUID(), null));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsAnApprovalOfAnEnrollmentThatDoesNotExist() {
        UUID enrollmentId = UUID.randomUUID();
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(enrollmentId, decision("Motivo")));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void rejectsAProfessorWithoutWritePermissionOnTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsAnApprovalOfAnEnrollmentThatIsNotPending() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        enrollment.setStatus(EnrollmentStatus.REJECTED);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsApprovalWhenCohortIsInactive() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        enrollment.getCourseCohort().setActive(false);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.approveException(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsRejectionWhenCohortIsInactive() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        enrollment.getCourseCohort().setActive(false);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.reject(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsAPendingEnrollmentWithAJustification() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(call -> persisted(call.getArgument(0)));

        Enrollment rejected = enrollmentService.reject(
                enrollment.getId(), decision("No figura en el padron de esta comision"));

        assertEquals(EnrollmentStatus.REJECTED, rejected.getStatus());
        assertEquals("No figura en el padron de esta comision", rejected.getDecisionReason());
        assertEquals(professorId, rejected.getLastUpdatedUser());
    }

    @Test
    void rejectsARejectionWithoutReason() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.reject(UUID.randomUUID(), decision("  ")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void rejectsARejectionFromAProfessorWithoutWritePermission() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.reject(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void rejectsARejectionOfAnEnrollmentThatIsNotPending() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        allowWriteFor(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.reject(enrollment.getId(), decision("Motivo")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void letsAGestorApproveWithoutBeingAssignedToTheCohort() {
        UUID gestorId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(courseCohortService.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.GESTOR, true, true));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Enrollment approved = enrollmentService.approveException(
                enrollment.getId(), decision("Intervencion administrativa"));

        assertEquals(EnrollmentStatus.VALIDATED, approved.getStatus());
        assertEquals(gestorId, approved.getLastUpdatedUser());
    }

    @Test
    void letsAGestorRejectWithoutBeingAssignedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        Enrollment enrollment = pendingEnrollment(cohortId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollment.getId()))
                .thenReturn(Optional.of(enrollment));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(courseCohortService.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.GESTOR, true, true));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Enrollment rejected = enrollmentService.reject(
                enrollment.getId(), decision("Rechazo administrativo"));

        assertEquals(EnrollmentStatus.REJECTED, rejected.getStatus());
    }

    private StudentRoster freeRosterEntry() {
        return StudentRoster.builder()
                .id(UUID.randomUUID())
                .studentNumber(STUDENT_NUMBER)
                .institutionalEmail(STUDENT_NUMBER + "@frc.utn.edu.ar")
                .active(true)
                .build();
    }

    @Test
    void bindsTheRosterEntryToTheFirstStudentThatClaimsIt() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentRoster entry = freeRosterEntry();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(entry));
        when(studentRosterRepository.save(any(StudentRoster.class))).thenAnswer(c -> c.getArgument(0));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.VALIDATED, enrollment.getStatus());
        assertEquals(studentId, entry.getStudentId());
    }

    @Test
    void rejectsAStudentNumberThatBelongsToAnotherStudent() {
        UUID cohortId = UUID.randomUUID();
        UUID attacker = UUID.randomUUID();
        StudentRoster entry = freeRosterEntry();
        entry.setStudentId(UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(currentUserProvider.getUserId()).thenReturn(attacker);
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, attacker))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(entry));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> enrollmentService.create(request()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(enrollmentRepository, never()).save(any(Enrollment.class));
    }

    @Test
    void letsTheOwnerReuseItsOwnStudentNumber() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentRoster entry = freeRosterEntry();
        entry.setStudentId(studentId);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.existsByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(false);
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.of(entry));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.VALIDATED, enrollment.getStatus());
        assertEquals("ROSTER_MATCH", enrollment.getEnrollmentType());
    }

    @Test
    void onlyAlertsTheProfessorsWhenTheStudentCreatesAPendingEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(INVITATION_CODE))
                .thenReturn(Optional.of(activeCohort(cohortId)));
        when(studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, STUDENT_NUMBER))
                .thenReturn(Optional.empty());
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(c -> persisted(c.getArgument(0)));

        Enrollment enrollment = enrollmentService.create(request());

        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
        verify(eventPublisher, never()).studentEnrolled(any(Enrollment.class));
        verify(eventPublisher).enrollmentRequestPending(enrollment);
    }

    @Test
    void getMyActiveEnrollmentsReturnsValidatedAndPendingEnrollments() {
        UUID studentId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(studentId);

        CourseCohort cohort1 = CourseCohort.builder()
                .id(UUID.randomUUID())
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();

        CourseCohort cohort2 = CourseCohort.builder()
                .id(UUID.randomUUID())
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();

        LocalDateTime now = LocalDateTime.now();
        Enrollment validatedEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000001"))
                .studentId(studentId)
                .courseCohort(cohort1)
                .status(EnrollmentStatus.VALIDATED)
                .enrolledDatetime(now)
                .active(true)
                .build();

        Enrollment pendingEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000002"))
                .studentId(studentId)
                .courseCohort(cohort2)
                .status(EnrollmentStatus.PENDING)
                .enrolledDatetime(now.minusDays(1))
                .active(true)
                .build();

        Enrollment rejectedEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000003"))
                .studentId(studentId)
                .courseCohort(cohort1)
                .status(EnrollmentStatus.REJECTED)
                .enrolledDatetime(now.minusDays(2))
                .active(true)
                .build();

        when(enrollmentRepository.findAllByStudentIdAndActiveTrue(studentId))
                .thenReturn(List.of(validatedEnrollment, pendingEnrollment, rejectedEnrollment));

        List<Enrollment> results = enrollmentService.getMyActiveEnrollments();

        assertNotNull(results);
        assertEquals(2, results.size());
        assertEquals(validatedEnrollment, results.get(0));
        assertEquals(pendingEnrollment, results.get(1));
    }

    @Test
    void getMyActiveEnrollmentsReturnsEmptyListWhenNoEnrollmentsFound() {
        UUID studentId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(enrollmentRepository.findAllByStudentIdAndActiveTrue(studentId)).thenReturn(List.of());

        List<Enrollment> results = enrollmentService.getMyActiveEnrollments();

        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    void getMyActiveEnrollmentsWithPagination() {
        UUID studentId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(studentId);

        CourseCohort cohort = new CourseCohort();
        cohort.setId(UUID.randomUUID());

        LocalDateTime now = LocalDateTime.now();
        Enrollment validatedEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000001"))
                .studentId(studentId)
                .courseCohort(cohort)
                .status(EnrollmentStatus.VALIDATED)
                .enrolledDatetime(now)
                .active(true)
                .build();

        Enrollment pendingEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000002"))
                .studentId(studentId)
                .courseCohort(cohort)
                .status(EnrollmentStatus.PENDING)
                .enrolledDatetime(now.minusDays(1))
                .active(true)
                .build();

        Enrollment rejectedEnrollment = Enrollment.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000003"))
                .studentId(studentId)
                .courseCohort(cohort)
                .status(EnrollmentStatus.REJECTED)
                .enrolledDatetime(now.minusDays(2))
                .active(true)
                .build();

        when(enrollmentRepository.findAllByStudentIdAndActiveTrue(studentId))
                .thenReturn(List.of(validatedEnrollment, pendingEnrollment, rejectedEnrollment));

        Page<Enrollment> page0 = enrollmentService.getMyActiveEnrollments(PageRequest.of(0, 1));
        assertNotNull(page0);
        assertEquals(1, page0.getContent().size());
        assertEquals(validatedEnrollment, page0.getContent().get(0));
        assertEquals(2L, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());

        Page<Enrollment> page1 = enrollmentService.getMyActiveEnrollments(PageRequest.of(1, 1));
        assertEquals(1, page1.getContent().size());
        assertEquals(pendingEnrollment, page1.getContent().get(0));

        Page<Enrollment> pageOut = enrollmentService.getMyActiveEnrollments(PageRequest.of(5, 1));
        assertTrue(pageOut.getContent().isEmpty());

        Page<Enrollment> hugePage = enrollmentService.getMyActiveEnrollments(PageRequest.of(Integer.MAX_VALUE, 20));
        assertTrue(hugePage.getContent().isEmpty());
        assertEquals(2L, hugePage.getTotalElements());
    }
}
