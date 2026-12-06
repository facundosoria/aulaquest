package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortActivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortDeactivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortServiceTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CourseBaseRepository courseBaseRepository;

    @Mock
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Mock
    private StudentRosterRepository studentRosterRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private OutboxEventPublisher eventPublisher;

    @Mock
    private ApplicationEventPublisher applicationEvents;

    @Mock
    private InvitationService invitationService;

    @Mock
    private CourseCohortCloningService cloningService;

    @Mock
    private CalibrationDueNotifier calibrationDue;

    @Mock
    private CohortAiToggledNotifier aiToggledNotifier;

    private InvitationCodeGenerator invitationCodeGenerator;
    private CourseCohortCreationService cohortCreationService;
    private CourseCohortService courseCohortService;

    @BeforeEach
    void setUp() {
        invitationCodeGenerator = new InvitationCodeGenerator(courseCohortRepository);
        CourseCohortProfessorAssigner professorAssigner = new CourseCohortProfessorAssigner(currentUserProvider);
        cohortCreationService = new CourseCohortCreationService(
                courseCohortRepository, courseBaseRepository, currentUserProvider, professorAssigner, cloningService,
                null, calibrationDue, applicationEvents, java.time.Clock.systemDefaultZone());
        CohortMembershipResolver membershipResolver = new CohortMembershipResolver(
                courseCohortRepository, courseCohortProfessorRepository, enrollmentRepository, currentUserProvider);
        courseCohortService = new CourseCohortService(
                courseCohortRepository, studentRosterRepository, currentUserProvider,
                invitationCodeGenerator, cohortCreationService, membershipResolver,
                new CohortActivationNotifier(eventPublisher, invitationService, calibrationDue,
                        new CohortNoticeRecipients(courseCohortProfessorRepository, enrollmentRepository)));
        courseCohortService.setAiToggledNotifier(aiToggledNotifier);
    }

    @Test
    void createsAnActiveCourseCohortInDraftStatusForAnActiveCourseBase() {
        UUID courseBaseId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LocalDate startDate = LocalDate.now().plusDays(10);
        LocalDate endDate = LocalDate.now().plusMonths(3);
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(professorId)
                .startDate(startDate)
                .endDate(endDate);

        CourseCohort saved = courseCohortService.create(request);

        ArgumentCaptor<CourseCohort> captor = ArgumentCaptor.forClass(CourseCohort.class);
        verify(courseCohortRepository).save(captor.capture());
        CourseCohort captured = captor.getValue();

        assertEquals(courseBase, captured.getCourseBase());
        assertEquals(CohortStatus.DRAFT, captured.getStatus());
        assertEquals(CalibrationStatus.PENDING, captured.getCalibrationStatus());
        assertFalse(captured.isAiEnabled());
        assertTrue(captured.isActive());
        assertNull(captured.getInvitationCode());
        assertNull(captured.getOrigin());
        assertEquals(startDate, captured.getStartDate());
        assertEquals(endDate, captured.getEndDate());

        assertNotNull(saved);
        assertEquals(courseBase, saved.getCourseBase());
        assertEquals(CohortStatus.DRAFT, saved.getStatus());
        assertEquals(CalibrationStatus.PENDING, saved.getCalibrationStatus());
        assertTrue(saved.isActive());
        assertNull(saved.getInvitationCode());
        assertNull(saved.getOrigin());
        assertEquals(startDate, saved.getStartDate());
        assertEquals(endDate, saved.getEndDate());
        verify(calibrationDue).notifyIfDue(saved);
        verify(applicationEvents).publishEvent(any(ProfessorAssigned.class));
    }

    @Test
    void publishesOneProfessorAssignedEventPerProfessorOnCreation() {
        UUID courseBaseId = UUID.randomUUID();
        UUID firstProfessorId = UUID.randomUUID();
        UUID secondProfessorId = UUID.randomUUID();
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(mock(CourseBase.class)));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorIds(List.of(firstProfessorId, secondProfessorId))
                .startDate(LocalDate.now().plusDays(10))
                .endDate(LocalDate.now().plusMonths(3));

        courseCohortService.create(request);

        ArgumentCaptor<ProfessorAssigned> captor = ArgumentCaptor.forClass(ProfessorAssigned.class);
        verify(applicationEvents, org.mockito.Mockito.times(2)).publishEvent(captor.capture());
        assertEquals(List.of(firstProfessorId, secondProfessorId),
                captor.getAllValues().stream().map(ProfessorAssigned::professorId).toList());
    }

    @Test
    void createsCourseCohortWithAiDisabledWhenRequested() {
        UUID courseBaseId = UUID.randomUUID();
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId))
                .thenReturn(Optional.of(mock(CourseBase.class)));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(UUID.randomUUID())
                .startDate(LocalDate.now().plusDays(10))
                .endDate(LocalDate.now().plusMonths(3))
                .aiEnabled(false);

        CourseCohort saved = courseCohortService.create(request);

        assertFalse(saved.isAiEnabled());
    }

    @Test
    void createsCourseCohortWithAssignedProfessor() {
        UUID courseBaseId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LocalDate startDate = LocalDate.now().plusDays(10);
        LocalDate endDate = LocalDate.now().plusMonths(3);
        UUID professorId = UUID.randomUUID();
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(professorId)
                .startDate(startDate)
                .endDate(endDate);

        CourseCohort saved = courseCohortService.create(request);

        ArgumentCaptor<CourseCohort> captor = ArgumentCaptor.forClass(CourseCohort.class);
        verify(courseCohortRepository).save(captor.capture());
        CourseCohort captured = captor.getValue();

        assertEquals(1, captured.getProfessors().size());
        assertEquals(professorId, captured.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, captured.getProfessors().get(0).getRole());

        assertEquals(1, saved.getProfessors().size());
        assertEquals(professorId, saved.getProfessors().get(0).getProfessorId());
    }

    @Test
    void createsCourseCohortWithExplicitProfessorsIncludingReadOnlyRole() {
        UUID courseBaseId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UUID readOnlyProfId = UUID.randomUUID();
        UUID regularProfId = UUID.randomUUID();

        LocalDate startDate = LocalDate.now().plusDays(5);
        LocalDate endDate = LocalDate.now().plusMonths(2);

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .startDate(startDate)
                .endDate(endDate)
                .professors(List.of(
                        new CohortProfessorAssignmentDto().professorId(readOnlyProfId).role(CohortProfessorRoleDto.PROFESSOR_READ_ONLY),
                        new CohortProfessorAssignmentDto().professorId(regularProfId).role(CohortProfessorRoleDto.PROFESSOR)
                ));

        CourseCohort saved = courseCohortService.create(request);

        assertNotNull(saved);
        assertEquals(2, saved.getProfessors().size());
        assertTrue(saved.getProfessors().stream().anyMatch(
                p -> p.getProfessorId().equals(readOnlyProfId) && p.getRole() == CohortProfessorRole.PROFESSOR_READ_ONLY));
        assertTrue(saved.getProfessors().stream().anyMatch(
                p -> p.getProfessorId().equals(regularProfId) && p.getRole() == CohortProfessorRole.PROFESSOR));
    }

    @Test
    void createsCourseCohortAndAssignsActingProfessorWhenNoExplicitProfessors() {
        UUID courseBaseId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UUID professorId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(professorId);


        LocalDate startDate = LocalDate.now().plusDays(5);
        LocalDate endDate = LocalDate.now().plusMonths(2);

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .startDate(startDate)
                .endDate(endDate);

        CourseCohort saved = courseCohortService.create(request);

        assertNotNull(saved);
        assertEquals(1, saved.getProfessors().size());
        assertEquals(professorId, saved.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, saved.getProfessors().get(0).getRole());
    }

    @Test
    void rejectsCreationWhenCourseBaseDoesNotExistOrIsInactive() {
        UUID missingId = UUID.randomUUID();
        when(courseBaseRepository.findByIdAndActiveTrue(missingId)).thenReturn(Optional.empty());

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(missingId)
                .professorId(UUID.randomUUID())
                .startDate(LocalDate.now().plusDays(10))
                .endDate(LocalDate.now().plusMonths(3));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.create(request));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals("Course Base not found or inactive", exception.getReason());
        verifyNoInteractions(courseCohortRepository);
    }

    @Test
    void rejectsCreationWhenStartDateIsBeforeToday() {
        UUID courseBaseId = UUID.randomUUID();
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(UUID.randomUUID())
                .startDate(LocalDate.now().minusDays(1))
                .endDate(LocalDate.now().plusMonths(1));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.create(request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("startDate cannot be before today", ex.getReason());

        verifyNoInteractions(courseBaseRepository, courseCohortRepository);
    }

    @Test
    void rejectsCreationWhenStartDateIsNotBeforeEndDate() {
        UUID courseBaseId = UUID.randomUUID();
        LocalDate start = LocalDate.now().plusMonths(3);
        LocalDate end = LocalDate.now().plusDays(10);
        CreateCourseCohortRequestDto requestAfter = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(UUID.randomUUID())
                .startDate(start)
                .endDate(end);

        ResponseStatusException exAfter = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.create(requestAfter));
        assertEquals(HttpStatus.BAD_REQUEST, exAfter.getStatusCode());

        CreateCourseCohortRequestDto requestEqual = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(UUID.randomUUID())
                .startDate(start)
                .endDate(start);

        ResponseStatusException exEqual = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.create(requestEqual));
        assertEquals(HttpStatus.BAD_REQUEST, exEqual.getStatusCode());

        verifyNoInteractions(courseBaseRepository, courseCohortRepository);
    }

    @Test
    void rejectsCreationWhenNoProfessorsAssigned() {
        UUID courseBaseId = UUID.randomUUID();
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .startDate(LocalDate.now().plusDays(10))
                .endDate(LocalDate.now().plusMonths(3));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.create(request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("At least one professor must be assigned to the course cohort", ex.getReason());

        verifyNoInteractions(courseBaseRepository, courseCohortRepository);
    }

    @Test
    void rejectsCreationWhenMandatoryFieldsAreMissing() {
        CreateCourseCohortRequestDto nullBase = new CreateCourseCohortRequestDto()
                .startDate(LocalDate.of(2026, 4, 1))
                .endDate(LocalDate.of(2026, 7, 31));

        assertThrows(ResponseStatusException.class, () -> courseCohortService.create(nullBase));

        CreateCourseCohortRequestDto nullStart = new CreateCourseCohortRequestDto()
                .courseBaseId(UUID.randomUUID())
                .endDate(LocalDate.of(2026, 7, 31));

        assertThrows(ResponseStatusException.class, () -> courseCohortService.create(nullStart));

        CreateCourseCohortRequestDto nullEnd = new CreateCourseCohortRequestDto()
                .courseBaseId(UUID.randomUUID())
                .startDate(LocalDate.of(2026, 4, 1));

        assertThrows(ResponseStatusException.class, () -> courseCohortService.create(nullEnd));

        verifyNoInteractions(courseBaseRepository, courseCohortRepository);
    }

    @Test
    void findsAnExistingCohortAndReturnsNullWhenMissing() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        when(courseCohortRepository.findByIdAndActiveTrue(id1)).thenReturn(Optional.of(cohort));
        when(courseCohortRepository.findByIdAndActiveTrue(id2)).thenReturn(Optional.empty());

        CourseCohort found = courseCohortService.findById(id1);
        assertNotNull(found);
        assertEquals(cohort, found);
        assertNull(courseCohortService.findById(id2));
    }

    @Test
    void getsCohortsByCourseBaseId() {
        UUID courseBaseId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));

        when(courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(courseBaseId)).thenReturn(List.of(cohort));

        List<CourseCohort> cohorts = courseCohortService.getCohortsByCourseBaseId(courseBaseId);
        assertEquals(1, cohorts.size());
        assertEquals(cohort, cohorts.get(0));
    }

    @Test
    void getsCohortEntityWithCourseBaseInitialized() {
        UUID id = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        when(courseCohortRepository.findByIdAndActiveTrue(id)).thenReturn(Optional.of(cohort));

        try (MockedStatic<Hibernate> hibernate = mockStatic(Hibernate.class)) {
            assertEquals(cohort, courseCohortService.getCohortEntity(id));
            hibernate.verify(() -> Hibernate.initialize(base));
            hibernate.verify(() -> Hibernate.initialize(cohort.getProfessors()));
        }
    }

    @Test
    void getsCohortEntityAndThrowsNotFoundWhenMissing() {
        UUID id = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(id)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.getCohortEntity(id));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void reportsNonExistentCohortsAndMissingWriteAccess() {
        UUID missingId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(missingId)).thenReturn(Optional.empty());

        assertFalse(courseCohortService.exists(missingId));
        assertFalse(courseCohortService.hasWriteAccess(missingId, professorId));
        assertFalse(courseCohortService.hasWriteAccess(missingId, null));
    }

    @Test
    void grantsWriteAccessToAnActiveWriteAssignment() {
        UUID id = UUID.randomUUID();
        UUID professorId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        CourseBase base = mock(CourseBase.class);
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.addProfessor(professorId, CohortProfessorRole.PROFESSOR);
        when(courseCohortRepository.findByIdAndActiveTrue(id)).thenReturn(Optional.of(cohort));

        assertTrue(courseCohortService.exists(id));
        assertTrue(courseCohortService.hasWriteAccess(id, professorId));
    }

    @Test
    void deniesWriteAccessToUnassignedOrReadOnlyProfessors() {
        UUID id = UUID.randomUUID();
        UUID writeProfessorId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID readProfessorId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        CourseBase base = mock(CourseBase.class);
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.addProfessor(writeProfessorId, CohortProfessorRole.PROFESSOR);
        cohort.addProfessor(readProfessorId, CohortProfessorRole.PROFESSOR_READ_ONLY);
        when(courseCohortRepository.findByIdAndActiveTrue(id)).thenReturn(Optional.of(cohort));

        assertFalse(courseCohortService.hasWriteAccess(id, readProfessorId));
        assertFalse(courseCohortService.hasWriteAccess(id, UUID.fromString("99999999-9999-9999-9999-999999999999")));
        assertFalse(courseCohortService.hasWriteAccess(id, null));
    }

    private CourseCohort cohortWithStatus(UUID cohortId, CohortStatus status) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(status);
        cohort.setActive(true);
        return cohort;
    }

    /**
     * Builds a cohort that already holds an invitation code, as it would be
     * after being activated. Regeneration only applies to these.
     *
     * @param cohortId Course Cohort identifier
     * @param status lifecycle status
     * @return cohort carrying a previous invitation code
     */
    private CourseCohort activatedCohort(UUID cohortId, CohortStatus status) {
        CourseCohort cohort = cohortWithStatus(cohortId, status);
        cohort.setInvitationCode("CODIGOPREVIO");
        return cohort;
    }

    private void allowInvitationManagement(UUID cohortId, UUID professorId, boolean allowed) {
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(professorId)
                .role(allowed ? CohortProfessorRole.PROFESSOR : CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(Optional.of(assignment));
    }

    @Test
    void generatesAnInvitationCodeForAnActiveCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activatedCohort(cohortId, CohortStatus.ACTIVE);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        allowInvitationManagement(cohortId, professorId, true);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any())).thenReturn(Optional.empty());
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        CourseCohort updated = courseCohortService.regenerateInvitationCode(cohortId);

        assertNotNull(updated.getInvitationCode());
        assertEquals(10, updated.getInvitationCode().length());
        assertTrue(updated.getInvitationCode().matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{10}"));
        assertEquals(professorId, updated.getLastUpdatedUser());
    }

    @Test
    void replacesThePreviousInvitationCode() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.ACTIVE);
        cohort.setInvitationCode("CODIGOVIEJO");
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        allowInvitationManagement(cohortId, professorId, true);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any())).thenReturn(Optional.empty());
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        CourseCohort updated = courseCohortService.regenerateInvitationCode(cohortId);

        assertNotEquals("CODIGOVIEJO", updated.getInvitationCode());
    }

    @Test
    void rejectsRegeneratingACodeForACohortThatNeverHadOne() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setInvitationCode(null);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        allowInvitationManagement(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.regenerateInvitationCode(cohortId));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void rejectsGeneratingACodeForAnArchivedCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ARCHIVED)));
        allowInvitationManagement(cohortId, professorId, true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.regenerateInvitationCode(cohortId));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void rejectsAProfessorWithoutWritePermissionOnTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        allowInvitationManagement(cohortId, professorId, false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.regenerateInvitationCode(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void rejectsGeneratingACodeForACohortThatDoesNotExist() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.regenerateInvitationCode(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void letsAGestorGenerateTheCodeWhenAssignedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(gestorId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.of(assignment));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any())).thenReturn(Optional.empty());
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        CourseCohort updated = courseCohortService.regenerateInvitationCode(cohortId);

        assertNotNull(updated.getInvitationCode());
    }

    @Test
    void rejectsGeneratingTheCodeForAGestorWithoutAssignmentToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class,
                () -> courseCohortService.regenerateInvitationCode(cohortId));
    }

    // --- Codigo de invitacion manual ---

    private CourseCohort customCodeCohort(UUID cohortId, UUID professorId) {
        CourseCohort cohort = activatedCohort(cohortId, CohortStatus.ACTIVE);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        allowInvitationManagement(cohortId, professorId, true);
        return cohort;
    }

    private void saveReturnsArgument() {
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void setsACustomCodeUpperCasedAndRecordsWhoChangedIt() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        customCodeCohort(cohortId, professorId);
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("MICODIGO-2026_A"))
                .thenReturn(Optional.empty());
        saveReturnsArgument();

        CourseCohort updated = courseCohortService.customizeInvitationCode(cohortId, "MiCodigo-2026_a");

        assertEquals("MICODIGO-2026_A", updated.getInvitationCode());
        assertEquals(professorId, updated.getLastUpdatedUser());
        assertNotNull(updated.getLastUpdatedDatetime());
        verify(courseCohortRepository).flush();
    }

    @Test
    void letsAGestorSetACustomCodeWhenAssignedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(gestorId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.of(assignment));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("GESTOR-01")).thenReturn(Optional.empty());
        saveReturnsArgument();

        CourseCohort updated = courseCohortService.customizeInvitationCode(cohortId, "gestor-01");

        assertEquals("GESTOR-01", updated.getInvitationCode());
    }

    @Test
    void rejectsSettingACustomCodeForAGestorWithoutAssignmentToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "gestor-01"));
    }

    @Test
    void trimsTheCustomCodeBeforeSavingIt() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("PIV-2026")).thenReturn(Optional.empty());
        saveReturnsArgument();

        assertEquals("PIV-2026", courseCohortService.customizeInvitationCode(cohortId, "  piv-2026\t").getInvitationCode());
    }

    @Test
    void acceptsCustomCodesAtTheOneAndTwentyCharacterLimits() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any())).thenReturn(Optional.empty());
        saveReturnsArgument();

        assertEquals("Z", courseCohortService.customizeInvitationCode(cohortId, "z").getInvitationCode());
        assertEquals("Q".repeat(20),
                courseCohortService.customizeInvitationCode(cohortId, "q".repeat(20)).getInvitationCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "MI CODIGO", "A&B", "A/B", "A#B", "A?B", "\u00f1andu",
        "A\u200BB", "p\u0131v", "\uD83D\uDE00"})
    void rejectsACustomCodeWithAnInvalidFormat(String code) {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, code));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void rejectsACustomCodeLongerThanTwentyCharacters() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "A".repeat(21)));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsANullCustomCode() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, null));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsACustomCodeAnotherActiveCohortUsesWhateverItsCase() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());
        CourseCohort owner = activatedCohort(UUID.randomUUID(), CohortStatus.ACTIVE);
        owner.setInvitationCode("PIV-2026");
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("PIV-2026")).thenReturn(Optional.of(owner));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "piv-2026"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void acceptsTheCohortsOwnCurrentCodeInAnotherCase() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = customCodeCohort(cohortId, UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("CODIGOPREVIO"))
                .thenReturn(Optional.of(cohort));
        saveReturnsArgument();

        assertEquals("CODIGOPREVIO",
                courseCohortService.customizeInvitationCode(cohortId, "codigoprevio").getInvitationCode());
    }

    @Test
    void turnsARaceOnTheUniqueIndexIntoAConflict() {
        UUID cohortId = UUID.randomUUID();
        customCodeCohort(cohortId, UUID.randomUUID());
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue("CARRERA-01")).thenReturn(Optional.empty());
        saveReturnsArgument();
        org.mockito.Mockito.doThrow(new DataIntegrityViolationException("uq_course_cohort_invitation_code_active"))
                .when(courseCohortRepository).flush();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "CARRERA-01"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    void rejectsACustomCodeForAnArchivedCohort() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ARCHIVED)));
        allowInvitationManagement(cohortId, UUID.randomUUID(), true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "NUEVO-01"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void rejectsACustomCodeForACohortThatNeverHadOne() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setInvitationCode(null);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        allowInvitationManagement(cohortId, UUID.randomUUID(), true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "NUEVO-01"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    void rejectsACustomCodeFromAReadOnlyProfessor() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(activatedCohort(cohortId, CohortStatus.ACTIVE)));
        allowInvitationManagement(cohortId, UUID.randomUUID(), false);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "NUEVO-01"));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any(CourseCohort.class));
    }

    @Test
    void rejectsACustomCodeForACohortThatDoesNotExist() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.customizeInvitationCode(cohortId, "NUEVO-01"));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void createsCourseCohortAndAssignsProfessorWhenCreatorHasProfessorRole() {
        UUID courseBaseId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(professorId)
                .startDate(LocalDate.now().plusDays(5))
                .endDate(LocalDate.now().plusMonths(3));

        CourseCohort created = courseCohortService.create(request);

        assertNotNull(created);
        assertEquals(1, created.getProfessors().size());
        assertEquals(professorId, created.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, created.getProfessors().get(0).getRole());
    }

    @Test
    void createsCourseCohortAndAssignsManagerWhenCreatorHasGestorRole() {
        UUID courseBaseId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(courseBaseId)).thenReturn(Optional.of(courseBase));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBaseId)
                .professorId(gestorId)
                .startDate(LocalDate.now().plusDays(5))
                .endDate(LocalDate.now().plusMonths(3));

        CourseCohort created = courseCohortService.create(request);

        assertNotNull(created);
        assertEquals(1, created.getProfessors().size());
        assertEquals(gestorId, created.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.GESTOR, created.getProfessors().get(0).getRole());
    }

    @Test
    void deactivatesCohortWhenUserIsGestor() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);

        courseCohortService.deactivate(cohortId);

        verify(courseCohortRepository).save(cohort);
        assertFalse(cohort.isActive());
        assertEquals(gestorId, cohort.getLastUpdatedUser());
        verify(calibrationDue).notifyDeactivated(cohort);
    }

    @Test
    void deactivatingACohortPublishesCourseCohortDeactivated() {
        UUID cohortId = UUID.randomUUID();
        UUID courseBaseId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.ARCHIVED);
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBase.getId()).thenReturn(courseBaseId);
        cohort.setCourseBase(courseBase);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);

        courseCohortService.deactivate(cohortId);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertNotNull(event.eventId());
        assertEquals(CourseEventTypes.COURSE_COHORT_DEACTIVATED, event.eventType());
        assertEquals(CourseEventTypes.COURSE_COHORT_DEACTIVATED_VERSION, event.eventVersion());
        assertEquals(CourseEventTypes.EVENT_PRODUCER, event.producer());
        CourseCohortDeactivated payload = assertInstanceOf(CourseCohortDeactivated.class, event.payload());
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(courseBaseId, payload.courseBaseId());
        assertEquals(gestorId, payload.actorId());
        assertEquals(event.timestamp(), payload.deactivatedAt());
        assertEquals(CohortStatus.ARCHIVED, cohort.getStatus());
    }

    @Test
    void aRejectedDeactivationPublishesNothing() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.ACTIVE);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);

        assertThrows(ResponseStatusException.class, () -> courseCohortService.deactivate(cohortId));

        verifyNoInteractions(eventPublisher, calibrationDue);
    }

    @Test
    void deactivatesCohortWhenUserIsAssignedWriteProfessor() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(professorId), any()))
                .thenReturn(true);

        courseCohortService.deactivate(cohortId);

        verify(courseCohortRepository).save(cohort);
        assertFalse(cohort.isActive());
        assertEquals(professorId, cohort.getLastUpdatedUser());
    }

    @Test
    void rejectsDeactivatingCohortWhenUserIsProfessorReadOnly() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(professorId), any()))
                .thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.deactivate(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void rejectsDeactivatingCohortWhenUserIsUnassignedProfessor() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        when(courseCohortProfessorRepository
                .existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                        eq(cohortId), eq(professorId), any()))
                .thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.deactivate(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void rejectsDeactivatingCohortWhenUserIsUnauthenticated() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId())
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthenticated"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.deactivate(cohortId));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void rejectsDeactivatingCohortWhenCohortNotFoundOrAlreadyDeactivated() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.deactivate(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void rejectsCreatingCohortWithDuplicateExplicitProfessors() {
        UUID baseId = UUID.randomUUID();
        UUID profId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));

        CohortProfessorAssignmentDto p1 = new CohortProfessorAssignmentDto();
        p1.setProfessorId(profId);
        p1.setRole(CohortProfessorRoleDto.PROFESSOR);

        CohortProfessorAssignmentDto p2 = new CohortProfessorAssignmentDto();
        p2.setProfessorId(profId);
        p2.setRole(CohortProfessorRoleDto.PROFESSOR);

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto();
        request.setCourseBaseId(baseId);
        request.setStartDate(LocalDate.now().plusDays(1));
        request.setEndDate(LocalDate.now().plusMonths(3));
        request.setProfessors(List.of(p1, p2));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Duplicate professor"));
    }

    @Test
    void rejectsCreatingCohortWithDuplicateExplicitProfessorsConflictingRoles() {
        UUID baseId = UUID.randomUUID();
        UUID profId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));

        CohortProfessorAssignmentDto p1 = new CohortProfessorAssignmentDto();
        p1.setProfessorId(profId);
        p1.setRole(CohortProfessorRoleDto.PROFESSOR);

        CohortProfessorAssignmentDto p2 = new CohortProfessorAssignmentDto();
        p2.setProfessorId(profId);
        p2.setRole(CohortProfessorRoleDto.PROFESSOR_READ_ONLY);

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto();
        request.setCourseBaseId(baseId);
        request.setStartDate(LocalDate.now().plusDays(1));
        request.setEndDate(LocalDate.now().plusMonths(3));
        request.setProfessors(List.of(p1, p2));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("conflicting roles"));
    }

    @Test
    void rejectsCreatingCohortWithDuplicateProfessorIds() {
        UUID baseId = UUID.randomUUID();
        UUID profId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(courseBaseRepository.findByIdAndActiveTrue(baseId)).thenReturn(Optional.of(base));

        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto();
        request.setCourseBaseId(baseId);
        request.setStartDate(LocalDate.now().plusDays(1));
        request.setEndDate(LocalDate.now().plusMonths(3));
        request.setProfessorIds(List.of(profId, profId));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> courseCohortService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Duplicate professor ID"));
    }

    @Test
    void activatesDraftCohortWithRosterWithoutApprovedCalibration() {
        UUID cohortId = UUID.randomUUID();
        UUID courseBaseId = UUID.randomUUID();
        UUID institutionId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        CourseBase courseBase = mock(CourseBase.class);
        Institution institution = mock(Institution.class);
        LocalDate startDate = LocalDate.of(2026, 4, 1);
        LocalDate endDate = LocalDate.of(2026, 7, 31);
        cohort.setCourseBase(courseBase);
        cohort.setStartDate(startDate);
        cohort.setEndDate(endDate);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        when(courseBase.getId()).thenReturn(courseBaseId);
        when(courseBase.getInstitution()).thenReturn(institution);
        when(institution.getId()).thenReturn(institutionId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId))
                .thenReturn(Optional.of(cohort));
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any()))
                .thenReturn(Optional.empty());
        when(courseCohortRepository.save(any(CourseCohort.class)))
                .thenAnswer(call -> call.getArgument(0));
        UUID titularId = UUID.randomUUID();
        when(courseCohortProfessorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(
                new CourseCohortProfessor(cohort, gestorId, CohortProfessorRole.GESTOR),
                new CourseCohortProfessor(cohort, titularId, CohortProfessorRole.PROFESSOR)));

        CourseCohort activated = courseCohortService.activateCohort(cohortId, null);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertNotNull(activated.getInvitationCode());
        assertEquals(10, activated.getInvitationCode().length());
        assertEquals(gestorId, activated.getLastUpdatedUser());
        verify(courseCohortRepository).save(cohort);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertNotNull(event.eventId());
        assertEquals(CourseEventTypes.COURSE_COHORT_ACTIVATED, event.eventType());
        assertEquals(CourseEventTypes.COURSE_COHORT_ACTIVATED_VERSION,
                event.eventVersion());
        assertNotNull(event.timestamp());
        assertEquals(CourseEventTypes.EVENT_PRODUCER, event.producer());
        CourseCohortActivated payload = assertInstanceOf(
                CourseCohortActivated.class, event.payload());
        assertEquals(cohortId, payload.courseCohortId());
        assertEquals(courseBaseId, payload.courseBaseId());
        assertEquals(institutionId, payload.institutionId());
        assertEquals(startDate, payload.startDate());
        assertEquals(endDate, payload.endDate());
        assertEquals(gestorId, payload.actorId());
        // #136: the notice goes to the staff, not to the gestor who activated it.
        assertEquals(List.of(titularId), payload.userIds());
        verify(invitationService).inviteNotInvited(cohortId);
    }

    @Test
    void activationWithoutAnActiveRosterEntrySucceeds() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, false);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertNotNull(activated.getInvitationCode());
        verify(courseCohortRepository).save(cohort);
    }

    @Test
    void activationStoresAiDisabledWhenRequested() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, false);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertFalse(activated.isAiEnabled());
    }

    @Test
    void activatesDraftCohortWithAiDisabledWhenCalibrationIsRejected() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setCalibrationStatus(CalibrationStatus.REJECTED);
        cohort.setAiEnabled(true);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, false);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertFalse(activated.isAiEnabled());
    }

    @Test
    void activationKeepsCurrentAiValueWhenNotProvided() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setAiEnabled(false);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, null);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertFalse(activated.isAiEnabled());
    }

    @Test
    void rejectsActivationWithAiWithoutApprovedCalibration() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        allowGestorActivation(cohortId, cohort);

        CourseException exception = assertThrows(
                CourseException.class,
                () -> courseCohortService.activateCohort(cohortId, true));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_CALIBRATION_NOT_APPROVED, exception.getCode());
        assertEquals(Map.of("calibrationStatus", "PENDING"), exception.getParams());
        assertEquals("Course Cohort calibration must be APPROVED", exception.getDetail());
        assertEquals(CohortStatus.DRAFT, cohort.getStatus());
        verify(courseCohortRepository, never()).save(any());
        verifyNoInteractions(eventPublisher, invitationService);
    }

    @Test
    void rejectsActivationWhenTheCohortAlreadyUsesAiWithoutApprovedCalibration() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setAiEnabled(true);
        cohort.setCalibrationStatus(CalibrationStatus.REJECTED);
        allowGestorActivation(cohortId, cohort);

        CourseException exception = assertThrows(
                CourseException.class,
                () -> courseCohortService.activateCohort(cohortId, null));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_CALIBRATION_NOT_APPROVED, exception.getCode());
        assertEquals(Map.of("calibrationStatus", "REJECTED"), exception.getParams());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void activatesWithAiWhenTheCalibrationIsApproved() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, true);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertTrue(activated.isAiEnabled());
        verify(aiToggledNotifier).notifyIfChanged(activated, false);
    }

    @Test
    void activatingWithAiClearsThePendingRequest() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        cohort.setAiRequestedAt(Instant.now());
        cohort.setAiRequestedBy(UUID.randomUUID());
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, true);

        assertTrue(activated.isAiEnabled());
        assertNull(activated.getAiRequestedAt());
        assertNull(activated.getAiRequestedBy());
    }

    @Test
    void activatingWithoutAiCancelsThePendingRequest() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setAiRequestedAt(Instant.now());
        cohort.setAiRequestedBy(UUID.randomUUID());
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, false);

        assertFalse(activated.isAiEnabled());
        assertNull(activated.getAiRequestedAt());
        assertNull(activated.getAiRequestedBy());
    }

    @Test
    void activatingWithoutAnAiChoiceKeepsThePendingRequest() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        cohort.setAiEnabled(false);
        Instant requestedAt = Instant.now();
        cohort.setAiRequestedAt(requestedAt);
        allowGestorActivation(cohortId, cohort);
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, null);

        assertFalse(activated.isAiEnabled());
        assertEquals(requestedAt, activated.getAiRequestedAt());
    }

    @Test
    void rejectsActivationWhenCohortIsNotDraft() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.ACTIVE);
        allowGestorActivation(cohortId, cohort);

        CourseException exception = assertThrows(
                CourseException.class,
                () -> courseCohortService.activateCohort(cohortId, null));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_NOT_DRAFT, exception.getCode());
        assertEquals(Map.of("status", "ACTIVE"), exception.getParams());
        assertEquals("Only a DRAFT Course Cohort can be activated", exception.getDetail());
        verifyNoInteractions(studentRosterRepository);
        verify(courseCohortRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void rejectsActivationRequestedWithoutWriteAccess() {
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> courseCohortService.activateCohort(UUID.randomUUID(), null));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(courseCohortRepository, studentRosterRepository);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void professorWithWriteAccessActivatesCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = activatableCohort(cohortId);
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(false);
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        when(courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
                eq(cohortId), eq(professorId), any())).thenReturn(true);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId))
                .thenReturn(Optional.of(cohort));
        allowSuccessfulActivation(cohortId);

        CourseCohort activated = courseCohortService.activateCohort(cohortId, false);

        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertEquals(professorId, activated.getLastUpdatedUser());
    }

    @Test
    void updatesCalibrationStatusFromEvaluationResult() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId))
                .thenReturn(Optional.of(cohort));
        when(courseCohortRepository.save(any(CourseCohort.class)))
                .thenAnswer(call -> call.getArgument(0));

        CourseCohort updated = courseCohortService.updateCalibrationStatus(
                cohortId, CalibrationStatus.APPROVED);

        assertEquals(CalibrationStatus.APPROVED, updated.getCalibrationStatus());
        assertNotNull(updated.getLastUpdatedDatetime());
        verify(courseCohortRepository).save(cohort);
    }

    @Test
    void ignoresRepeatedCalibrationResult() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId))
                .thenReturn(Optional.of(cohort));

        CourseCohort updated = courseCohortService.updateCalibrationStatus(
                cohortId, CalibrationStatus.APPROVED);

        assertEquals(cohort, updated);
        verify(courseCohortRepository, never()).save(any());
    }

    private void allowGestorActivation(UUID cohortId, CourseCohort cohort) {
        when(currentUserProvider.hasRole("GESTOR")).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId))
                .thenReturn(Optional.of(cohort));
    }

    private void allowSuccessfulActivation(UUID cohortId) {
        when(courseCohortRepository.findByInvitationCodeAndActiveTrue(any()))
                .thenReturn(Optional.empty());
        when(courseCohortRepository.save(any(CourseCohort.class)))
                .thenAnswer(call -> call.getArgument(0));
    }

    private CourseCohort activatableCohort(UUID cohortId) {
        CourseCohort cohort = cohortWithStatus(cohortId, CohortStatus.DRAFT);
        CourseBase courseBase = mock(CourseBase.class);
        when(courseBase.getInstitution()).thenReturn(mock(Institution.class));
        cohort.setCourseBase(courseBase);
        return cohort;
    }

    @Test
    void rejectsGestorMembershipWithoutBeingAssigned() {
        UUID cohortId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(gestorId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.empty());
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, gestorId))
                .thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> courseCohortService.getMembership(cohortId));
    }

    @Test
    void resolvesProfessorMembershipFromTheirCohortAssignment() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(Optional.of(assignment));

        CohortMembership membership = courseCohortService.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR, membership.getRole());
        assertTrue(membership.isCanRead());
        assertTrue(membership.isCanWrite());
        verifyNoInteractions(enrollmentRepository);
    }

    @Test
    void resolvesReadOnlyProfessorMembershipWithoutWriteAccess() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(Optional.of(assignment));

        CohortMembership membership = courseCohortService.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR_READ_ONLY, membership.getRole());
        assertTrue(membership.isCanRead());
        assertFalse(membership.isCanWrite());
    }

    @Test
    void resolvesGestorMembershipFromCohortGestorAssignment() {
        UUID cohortId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(professorId);
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .professorId(professorId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, professorId))
                .thenReturn(Optional.of(assignment));

        CohortMembership membership = courseCohortService.getMembership(cohortId);

        assertEquals(CohortMembershipRole.GESTOR, membership.getRole());
        assertTrue(membership.isCanWrite());
    }

    @Test
    void resolvesStudentMembershipForAValidatedActiveEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.empty());
        Enrollment enrollment = Enrollment.builder()
                .studentId(studentId)
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build();
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        CohortMembership membership = courseCohortService.getMembership(cohortId);

        assertEquals(CohortMembershipRole.STUDENT, membership.getRole());
        assertTrue(membership.isCanRead());
        assertFalse(membership.isCanWrite());
    }

    @Test
    void rejectsMembershipForAStudentWithOnlyAPendingEnrollment() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.empty());
        Enrollment enrollment = Enrollment.builder()
                .studentId(studentId)
                .status(EnrollmentStatus.PENDING)
                .active(true)
                .build();
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.getMembership(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void rejectsMembershipForAUserWithNoRelationToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId))
                .thenReturn(Optional.of(cohortWithStatus(cohortId, CohortStatus.ACTIVE)));
        when(currentUserProvider.getUserId()).thenReturn(strangerId);
        when(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, strangerId))
                .thenReturn(Optional.empty());
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, strangerId))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.getMembership(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void rejectsMembershipForACohortThatDoesNotExist() {
        UUID cohortId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseCohortService.getMembership(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(currentUserProvider, courseCohortProfessorRepository, enrollmentRepository);
    }
}
