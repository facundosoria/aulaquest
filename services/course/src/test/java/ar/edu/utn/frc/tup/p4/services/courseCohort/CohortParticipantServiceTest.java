package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ChangeParticipantRoleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantFocusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.SyncParticipantGroupsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCohortProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import ar.edu.utn.frc.tup.p4.mappers.CohortParticipantMapper;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantFilter;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentEventPublisher;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortParticipantServiceTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private CohortGroupRepository cohortGroupRepository;

    @Mock
    private CohortGroupMemberRepository cohortGroupMemberRepository;

    @Mock
    private StudentGroupChangedEventPublisher groupChangedEvents;

    @Mock
    private UsersProfileClient usersProfileClient;

    @Mock
    private CohortNameSearch nameSearch;

    @Mock
    private CohortParticipantRepository cohortParticipantRepository;

    @Mock
    private CalibrationDueNotifier calibrationDue;

    @Mock
    private ProfessorUnassignedEventPublisher professorUnassignedEvents;

    @Mock
    private EnrollmentEventPublisher enrollmentEvents;

    @Mock
    private EnrollmentWithdrawalRepository withdrawalRepository;

    private final CohortParticipantMapper participantMapper = new CohortParticipantMapper();

    private CohortParticipantService service;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID actorUserId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lenient().when(membershipResolver.canManageAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isGestor() || currentUserProvider.isAdmin());
        lenient().when(membershipResolver.canReadAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isAdmin());
        lenient().when(nameSearch.matching(any(), any())).thenReturn(UsersDirectoryClient.Matches.NONE);
        CohortParticipantProfileEnricher profileEnricher = new CohortParticipantProfileEnricher();
        CohortParticipantDtoBuilder dtoBuilder = new CohortParticipantDtoBuilder(profileEnricher);
        CohortParticipantGroupManager groupManager = new CohortParticipantGroupManager(
                enrollmentRepository,
                courseCohortRepository,
                membershipResolver,
                currentUserProvider,
                cohortGroupRepository,
                cohortGroupMemberRepository,
                dtoBuilder,
                groupChangedEvents);
        CohortParticipantRoleManager roleManager = new CohortParticipantRoleManager(
                enrollmentRepository,
                professorRepository,
                cohortGroupMemberRepository,
                membershipResolver,
                currentUserProvider,
                dtoBuilder,
                calibrationDue,
                professorUnassignedEvents,
                enrollmentEvents,
                withdrawalRepository);

        service = new CohortParticipantService(
                courseCohortRepository,
                cohortParticipantRepository,
                participantMapper,
                profileEnricher,
                groupManager,
                roleManager,
                usersProfileClient,
                currentUserProvider,
                membershipResolver,
                nameSearch);
    }

    @Test
    void throwsNotFoundWhenCohortDoesNotExist() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getParticipants(cohortId, CohortParticipantQuery.none(), PageRequest.of(0, 10)));

        assertEquals(404, ex.getStatusCode().value());
        assertEquals("Course Cohort not found", ex.getReason());
    }

    @Test
    void throwsForbiddenWhenStudentRequestsAllRoles() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortMembershipRole.STUDENT, true, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getParticipants(cohortId, CohortParticipantQuery.none(), PageRequest.of(0, 10)));

        assertEquals(403, ex.getStatusCode().value());
        assertEquals("User lacks sufficient permissions", ex.getReason());
    }

    @Test
    void allowsValidatedStudentToRequestStudentParticipants() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortMembershipRole.STUDENT, true, false));
        when(cohortParticipantRepository.findParticipants(
                eq(filter("STUDENT")), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, roleQuery("STUDENT"), PageRequest.of(0, 10));

        assertNotNull(result);
        verify(cohortParticipantRepository).findParticipants(
                filter("STUDENT"), PageRequest.of(0, 10));
    }

    @Test
    void allowsValidatedStudentToRequestProfessorParticipants() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortMembershipRole.STUDENT, true, false));
        when(cohortParticipantRepository.findParticipants(
                eq(filter("PROFESSOR")), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, roleQuery("PROFESSOR"), PageRequest.of(0, 10));

        assertNotNull(result);
        verify(cohortParticipantRepository).findParticipants(
                filter("PROFESSOR"), PageRequest.of(0, 10));
    }

    @Test
    void allowsGestorWithoutCheckingMembership() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);

        Page<CohortParticipantView> mockPage = new PageImpl<>(List.of());
        when(cohortParticipantRepository.findParticipants(any(CohortParticipantFilter.class), any(Pageable.class)))
                .thenReturn(mockPage);

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, roleQuery("ALL"), PageRequest.of(0, 10));

        assertNotNull(result);
        verify(cohortParticipantRepository).findParticipants(filter(null), PageRequest.of(0, 10));
    }

    @Test
    void allowsAssignedProfessor() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR, true, true));

        Page<CohortParticipantView> mockPage = new PageImpl<>(List.of());
        when(cohortParticipantRepository.findParticipants(eq(new CohortParticipantFilter(
                cohortId, "STUDENT", List.of(), null, false, List.of("test"), List.of(), List.of())), any(Pageable.class)))
                .thenReturn(mockPage);

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, new CohortParticipantQuery("estudiante", "TEST", null, null, false, null), PageRequest.of(0, 10));

        assertNotNull(result);
        verify(cohortParticipantRepository).findParticipants(new CohortParticipantFilter(
                cohortId, "STUDENT", List.of(), null, false, List.of("test"), List.of(), List.of()), PageRequest.of(0, 10));
    }

    @Test
    void participantListReturnsStudentOnceWithAllGroups() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new ar.edu.utn.frc.tup.p4.entities.CourseBase(
                null, null, "Test Course", null, null, null, TestOrganization.ID));
        cohort.setId(cohortId);
        CohortGroup firstGroup = group(cohort, "Grupo A");
        CohortGroup secondGroup = group(cohort, "Grupo B");
        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);

        CohortParticipantView projection = org.mockito.Mockito.mock(CohortParticipantView.class);
        when(projection.getId()).thenReturn(enrollmentId);
        when(projection.getUserId()).thenReturn(UUID.randomUUID());
        when(projection.getRole()).thenReturn("STUDENT");
        when(projection.getStatus()).thenReturn("VALIDATED");

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortParticipantRepository.findParticipants(eq(filter("STUDENT")), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(projection)));
        when(cohortGroupMemberRepository.findActiveByEnrollmentIds(List.of(enrollmentId))).thenReturn(List.of(
                CohortGroupMember.builder().cohortGroup(firstGroup).enrollment(enrollment).active(true).build(),
                CohortGroupMember.builder().cohortGroup(secondGroup).enrollment(enrollment).active(true).build()));

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, roleQuery("STUDENT"), PageRequest.of(0, 10));

        assertEquals(1, result.getTotalElements());
        assertEquals(2, result.getContent().get(0).getGroups().size());
        assertNull(result.getContent().get(0).getGroupId());
    }

    @Test
    void getParticipants_batchEnrichesParticipantsFromUsersService() {
        UUID enrollmentId = UUID.randomUUID();
        String email = "student@test.com";

        CohortParticipantView projection = org.mockito.Mockito.mock(CohortParticipantView.class);
        when(projection.getId()).thenReturn(enrollmentId);
        when(projection.getUserId()).thenReturn(null);
        when(projection.getEmail()).thenReturn(email);
        when(projection.getRole()).thenReturn("STUDENT");
        when(projection.getStatus()).thenReturn("PENDING");

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortParticipantRepository.findParticipants(any(CohortParticipantFilter.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(projection)));
        when(cohortGroupMemberRepository.findActiveByEnrollmentIds(List.of(enrollmentId))).thenReturn(List.of());

        java.time.Instant lastLogin = java.time.Instant.parse("2026-03-20T10:00:00Z");
        ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto userResponse =
                new ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto(
                        UUID.randomUUID(),
                        email,
                        "Juan",
                        "Perez",
                        "Juan Perez",
                        "STUDENT",
                        "ACTIVE",
                        lastLogin,
                        "REGISTERED"
                );

        when(usersProfileClient.fetchProfilesByEmails(eq(List.of(email)), any())).thenReturn(List.of(userResponse));

        Page<CohortParticipantDto> result = service.getParticipants(
                cohortId, CohortParticipantQuery.none(), PageRequest.of(0, 10));

        assertEquals(1, result.getTotalElements());
        CohortParticipantDto participant = result.getContent().get(0);
        assertEquals("Juan", participant.getFirstName());
        assertEquals("Perez", participant.getLastName());
        assertEquals("Juan Perez", participant.getFullName());
        assertNotNull(participant.getLastConnectionDatetime());
        verify(usersProfileClient).fetchProfilesByEmails(eq(List.of(email)), any());
    }

    @Test
    void throwsForbiddenWhenNoMembershipAndNotGestor() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getParticipants(cohortId, CohortParticipantQuery.none(), PageRequest.of(0, 10)));

        assertEquals(403, ex.getStatusCode().value());
    }

    @Test
    void changeParticipantRole_selfModificationForbidden() {
        UUID targetUserId = actorUserId;
        UUID enrollmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(targetUserId);
        enrollment.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto();
        req.setNewRole(CohortParticipantRoleDto.PROFESSOR);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.changeParticipantRole(cohortId, enrollmentId, req));

        assertEquals(400, ex.getStatusCode().value());
        assertEquals("Users cannot modify their own role", ex.getReason());
    }

    @Test
    void changeParticipantRole_professorCannotGrantGestorRole() {
        UUID targetUserId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(targetUserId);
        enrollment.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);
        when(membershipResolver.getMembership(cohortId))
                .thenReturn(new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR, true, true));

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto();
        req.setNewRole(CohortParticipantRoleDto.GESTOR);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.changeParticipantRole(cohortId, enrollmentId, req));

        assertEquals(403, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("PROFESSOR cannot grant GESTOR role"));
    }

    @Test
    void changeParticipantRole_gestorCanGrantProfessorRole() {
        UUID targetUserId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID));
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(targetUserId);
        enrollment.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, targetUserId))
                .thenReturn(Optional.empty());

        CourseCohortProfessor savedProf = new CourseCohortProfessor(cohort, targetUserId, CohortProfessorRole.PROFESSOR);
        savedProf.setId(UUID.randomUUID());
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenReturn(savedProf);
        when(usersProfileClient.fetchProfile(targetUserId.toString(), TestOrganization.ID)).thenReturn(Map.of(
                "firstName", "Pepe",
                "lastName", "Grillo",
                "email", "usuario158@example.com"
        ));

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto();
        req.setNewRole(CohortParticipantRoleDto.PROFESSOR);

        CohortParticipantDto result = service.changeParticipantRole(cohortId, enrollmentId, req);

        assertNotNull(result);
        assertEquals(CohortParticipantRoleDto.PROFESSOR, result.getRole());
        assertEquals("Pepe", result.getFirstName());
        assertEquals("Grillo", result.getLastName());
        assertEquals("Pepe Grillo", result.getFullName());
    }

    @Test
    void changeParticipantRole_transitionToStudent_reactivatesExistingEnrollment() {
        UUID targetUserId = UUID.randomUUID();
        UUID profAssignmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor(cohort, targetUserId, CohortProfessorRole.PROFESSOR_READ_ONLY);
        prof.setId(profAssignmentId);
        prof.setActive(true);

        Enrollment priorEnrollment = new Enrollment();
        priorEnrollment.setId(UUID.randomUUID());
        priorEnrollment.setCourseCohort(cohort);
        priorEnrollment.setStudentId(targetUserId);
        priorEnrollment.setStatus(EnrollmentStatus.VALIDATED);
        priorEnrollment.setActive(false);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profAssignmentId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profAssignmentId)).thenReturn(Optional.of(prof));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findFirstByCourseCohortIdAndStudentId(cohortId, targetUserId))
                .thenReturn(Optional.of(priorEnrollment));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto();
        req.setNewRole(CohortParticipantRoleDto.STUDENT);

        CohortParticipantDto dto = service.changeParticipantRole(cohortId, profAssignmentId, req);

        assertNotNull(dto);
        assertEquals(CohortParticipantRoleDto.STUDENT, dto.getRole());
        assertEquals(priorEnrollment.getId(), dto.getId());
        assertTrue(priorEnrollment.isActive());
        verify(professorRepository).save(prof);
        verify(enrollmentRepository).save(priorEnrollment);
        // Going from staff to student is an unassignment for the contract (KAFKA-EVENT-CONTRACTS.md).
        verify(professorUnassignedEvents).professorUnassigned(cohort, targetUserId, actorUserId);
    }

    @Test
    void changeParticipantRole_transitionToStudent_doesNotPublishUnassignedWhenAlreadyInactive() {
        UUID targetUserId = UUID.randomUUID();
        UUID profAssignmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor(cohort, targetUserId, CohortProfessorRole.PROFESSOR_READ_ONLY);
        prof.setId(profAssignmentId);
        prof.setActive(false);

        Enrollment priorEnrollment = new Enrollment();
        priorEnrollment.setId(UUID.randomUUID());
        priorEnrollment.setCourseCohort(cohort);
        priorEnrollment.setStudentId(targetUserId);
        priorEnrollment.setStatus(EnrollmentStatus.VALIDATED);
        priorEnrollment.setActive(false);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profAssignmentId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profAssignmentId)).thenReturn(Optional.of(prof));

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto();
        req.setNewRole(CohortParticipantRoleDto.STUDENT);

        // When prof is inactive, roleManager.changeParticipantRole finds professorOpt empty because filter(p -> p.isActive())
        // which throws 404
        assertThrows(ResponseStatusException.class,
                () -> service.changeParticipantRole(cohortId, profAssignmentId, req));
        verify(professorUnassignedEvents, never()).professorUnassigned(any(), any(), any());
    }

    @Test
    void assignParticipantGroup_success() {
        UUID enrollmentId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setName("Grupo Alfa");
        group.setCourseCohort(cohort);
        group.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId)).thenReturn(List.of());
        when(cohortGroupRepository.findById(groupId)).thenReturn(Optional.of(group));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);

        AssignParticipantGroupRequestDto req = new AssignParticipantGroupRequestDto();
        req.cohortGroupId(groupId);

        CohortParticipantDto dto = service.assignParticipantGroup(cohortId, enrollmentId, req);

        assertNotNull(dto);
        assertEquals(groupId, dto.getGroupId());
        assertEquals("Grupo Alfa", dto.getGroupName());
        assertEquals(1, dto.getGroups().size());
        verify(cohortGroupMemberRepository).save(any(CohortGroupMember.class));
    }

    @Test
    void assignParticipantGroup_idempotentWhenSameGroupAlreadyAssigned() {
        UUID enrollmentId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setName("Grupo Alfa");
        group.setCourseCohort(cohort);
        group.setActive(true);

        CohortGroupMember existingMember = CohortGroupMember.builder()
                .cohortGroup(group)
                .enrollment(enrollment)
                .active(true)
                .build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findById(groupId)).thenReturn(Optional.of(group));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId))
                .thenReturn(List.of(existingMember));

        AssignParticipantGroupRequestDto req = new AssignParticipantGroupRequestDto();
        req.cohortGroupId(groupId);

        CohortParticipantDto dto = service.assignParticipantGroup(cohortId, enrollmentId, req);

        assertNotNull(dto);
        assertEquals(groupId, dto.getGroupId());
        assertEquals(1, dto.getGroups().size());
        // Verify no insert or flush is performed
        verify(cohortGroupMemberRepository, org.mockito.Mockito.never()).save(any(CohortGroupMember.class));
        verify(cohortGroupMemberRepository, org.mockito.Mockito.never()).flush();
    }

    @Test
    void assignParticipantGroup_preservesOtherActiveMemberships() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup firstGroup = group(cohort, "Grupo A");
        CohortGroup secondGroup = group(cohort, "Grupo B");
        CohortGroupMember firstMembership = CohortGroupMember.builder()
                .cohortGroup(firstGroup)
                .enrollment(enrollment)
                .active(true)
                .build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findById(secondGroup.getId())).thenReturn(Optional.of(secondGroup));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId))
                .thenReturn(List.of(firstMembership));

        CohortParticipantDto dto = service.assignParticipantGroup(cohortId, enrollmentId,
                new AssignParticipantGroupRequestDto().cohortGroupId(secondGroup.getId()));

        assertTrue(firstMembership.isActive());
        assertEquals(2, dto.getGroups().size());
        assertNull(dto.getGroupId());
        verify(cohortGroupMemberRepository).save(any(CohortGroupMember.class));
    }

    @Test
    void replaceParticipantGroup_deactivatesOtherActiveMemberships() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup firstGroup = group(cohort, "Grupo A");
        CohortGroup targetGroup = group(cohort, "Grupo B");
        CohortGroupMember firstMembership = CohortGroupMember.builder()
                .cohortGroup(firstGroup)
                .enrollment(enrollment)
                .active(true)
                .build();
        CohortGroupMember targetMembership = CohortGroupMember.builder()
                .cohortGroup(targetGroup)
                .enrollment(enrollment)
                .active(true)
                .build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findById(targetGroup.getId())).thenReturn(Optional.of(targetGroup));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId))
                .thenReturn(List.of(firstMembership, targetMembership));

        CohortParticipantDto dto = service.replaceParticipantGroup(cohortId, enrollmentId,
                new AssignParticipantGroupRequestDto().cohortGroupId(targetGroup.getId()));

        assertFalse(firstMembership.isActive());
        assertTrue(targetMembership.isActive());
        assertEquals(1, dto.getGroups().size());
        assertEquals(targetGroup.getId(), dto.getGroupId());
        verify(cohortGroupMemberRepository).saveAll(List.of(firstMembership, targetMembership));
        verify(cohortGroupMemberRepository, org.mockito.Mockito.never()).save(any(CohortGroupMember.class));
        verify(groupChangedEvents).studentGroupChanged(
                eq(enrollment), eq(List.of(firstGroup.getId(), targetGroup.getId())),
                eq(targetGroup.getId()), eq(actorUserId), any(LocalDateTime.class));
    }

    @Test
    void replaceParticipantGroup_createsTargetMembershipWhenMissing() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup firstGroup = group(cohort, "Grupo A");
        CohortGroup targetGroup = group(cohort, "Grupo B");
        CohortGroupMember firstMembership = CohortGroupMember.builder()
                .cohortGroup(firstGroup)
                .enrollment(enrollment)
                .active(true)
                .build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findById(targetGroup.getId())).thenReturn(Optional.of(targetGroup));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId))
                .thenReturn(List.of(firstMembership));

        CohortParticipantDto dto = service.replaceParticipantGroup(cohortId, enrollmentId,
                new AssignParticipantGroupRequestDto().cohortGroupId(targetGroup.getId()));

        assertFalse(firstMembership.isActive());
        assertEquals(1, dto.getGroups().size());
        assertEquals(targetGroup.getId(), dto.getGroupId());
        verify(cohortGroupMemberRepository).saveAll(List.of(firstMembership));
        verify(cohortGroupMemberRepository).save(any(CohortGroupMember.class));
        verify(groupChangedEvents).studentGroupChanged(
                eq(enrollment), eq(List.of(firstGroup.getId())),
                eq(targetGroup.getId()), eq(actorUserId), any(LocalDateTime.class));
    }

    @Test
    void removeParticipantGroup_preservesOtherMemberships() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup removedGroup = group(cohort, "Grupo A");
        CohortGroup remainingGroup = group(cohort, "Grupo B");
        CohortGroupMember removedMembership = CohortGroupMember.builder()
                .cohortGroup(removedGroup).enrollment(enrollment).active(true).build();
        CohortGroupMember remainingMembership = CohortGroupMember.builder()
                .cohortGroup(remainingGroup).enrollment(enrollment).active(true).build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupMemberRepository.findByCohortGroupIdAndEnrollmentIdAndActiveTrue(
                removedGroup.getId(), enrollmentId)).thenReturn(Optional.of(removedMembership));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId))
                .thenReturn(List.of(remainingMembership));

        CohortParticipantDto dto = service.removeParticipantGroup(
                cohortId, enrollmentId, removedGroup.getId());

        assertFalse(removedMembership.isActive());
        assertEquals(1, dto.getGroups().size());
        assertEquals(remainingGroup.getId(), dto.getGroupId());
        verify(cohortGroupMemberRepository).saveAndFlush(removedMembership);
    }

    @Test
    void assignParticipantGroup_throwsBadRequestWhenStatusNotValidated() {
        UUID enrollmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.PENDING);
        enrollment.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));

        AssignParticipantGroupRequestDto req = new AssignParticipantGroupRequestDto();
        req.cohortGroupId(UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.assignParticipantGroup(cohortId, enrollmentId, req));

        assertEquals(400, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("Cannot assign a group to a student with enrollment status PENDING"));
    }

    @Test
    void syncParticipantGroups_success_assignsMultipleGroups() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup groupA = group(cohort, "Grupo A");
        CohortGroup groupB = group(cohort, "Grupo B");

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findAllById(any())).thenReturn(List.of(groupA, groupB));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId)).thenReturn(List.of());

        SyncParticipantGroupsRequestDto req = new SyncParticipantGroupsRequestDto()
                .cohortGroupIds(List.of(groupA.getId(), groupB.getId()));

        CohortParticipantDto result = service.syncParticipantGroups(cohortId, enrollmentId, req);

        assertNotNull(result);
        assertEquals(2, result.getGroups().size());
        verify(cohortGroupMemberRepository).saveAll(any());
    }

    @Test
    void syncParticipantGroups_clearsAllGroupsWhenEmptyList() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup existingGroup = group(cohort, "Grupo A");
        CohortGroupMember membership = CohortGroupMember.builder()
                .cohortGroup(existingGroup).enrollment(enrollment).active(true).build();

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId)).thenReturn(List.of(membership));

        SyncParticipantGroupsRequestDto req = new SyncParticipantGroupsRequestDto()
                .cohortGroupIds(List.of());

        CohortParticipantDto result = service.syncParticipantGroups(cohortId, enrollmentId, req);

        assertNotNull(result);
        assertTrue(result.getGroups().isEmpty());
        assertFalse(membership.isActive());
    }

    @Test
    void syncParticipantGroups_throwsBadRequestWhenGroupFromAnotherCohort() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohort otherCohort = new CourseCohort();
        otherCohort.setId(UUID.randomUUID());
        otherCohort.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup foreignGroup = group(otherCohort, "Grupo Ext");

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findAllById(any())).thenReturn(List.of(foreignGroup));

        SyncParticipantGroupsRequestDto req = new SyncParticipantGroupsRequestDto()
                .cohortGroupIds(List.of(foreignGroup.getId()));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.syncParticipantGroups(cohortId, enrollmentId, req));

        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void updateProfessorStatus_withdrawByGestor_success() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR);
        prof.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any())).thenReturn(2L);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(i -> i.getArgument(0));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason("Baja");

        CohortParticipantDto dto = service.updateProfessorStatus(cohortId, targetProfAssignmentId, req);

        assertNotNull(dto);
        assertEquals("WITHDRAWN", dto.getStatus());
        assertFalse(prof.isActive());
        verify(professorRepository).save(prof);
        verify(professorUnassignedEvents).professorUnassigned(cohort, targetProfUserId, actorUserId);
    }

    @Test
    void updateProfessorStatus_withdrawReadOnlyByProfessor_success() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR_READ_ONLY);
        prof.setActive(true);

        CohortMembership titularMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);
        when(membershipResolver.getMembership(cohortId)).thenReturn(titularMembership);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(i -> i.getArgument(0));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason(null);

        CohortParticipantDto dto = service.updateProfessorStatus(cohortId, targetProfAssignmentId, req);

        assertNotNull(dto);
        assertEquals("WITHDRAWN", dto.getStatus());
        assertFalse(prof.isActive());
    }

    @Test
    void updateProfessorStatus_withdrawGestorByProfessor_throwsForbidden() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.GESTOR);
        prof.setActive(true);

        CohortMembership titularMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);
        when(membershipResolver.getMembership(cohortId)).thenReturn(titularMembership);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.updateProfessorStatus(cohortId, targetProfAssignmentId, req));

        assertEquals(403, ex.getStatusCode().value());
    }

    @Test
    void updateProfessorStatus_withdrawTitularByProfessor_success() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR);
        prof.setActive(true);

        CohortMembership titularMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);
        when(membershipResolver.getMembership(cohortId)).thenReturn(titularMembership);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any())).thenReturn(2L);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason("Retired");

        CohortParticipantDto dto = service.updateProfessorStatus(cohortId, targetProfAssignmentId, req);

        assertNotNull(dto);
        assertEquals("WITHDRAWN", dto.getStatus());
        assertFalse(prof.isActive());
        verify(professorUnassignedEvents).professorUnassigned(cohort, targetProfUserId, actorUserId);
    }

    @Test
    void updateProfessorStatus_selfWithdrawal_throwsBadRequest() {
        UUID targetProfAssignmentId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(actorUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR);
        prof.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.updateProfessorStatus(cohortId, targetProfAssignmentId, req));

        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void updateProfessorStatus_lastTitularProfessor_throwsConflict() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR);
        prof.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any())).thenReturn(1L);

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.updateProfessorStatus(cohortId, targetProfAssignmentId, req));

        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void updateProfessorStatus_alreadyWithdrawn_throwsConflict() {
        UUID targetProfAssignmentId = UUID.randomUUID();
        UUID targetProfUserId = UUID.randomUUID();

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.setId(targetProfAssignmentId);
        prof.setCourseCohort(cohort);
        prof.setProfessorId(targetProfUserId);
        prof.setRole(CohortProfessorRole.PROFESSOR);
        prof.setActive(false);

        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(professorRepository.findByIdAndCourseCohortId(targetProfAssignmentId, cohortId)).thenReturn(Optional.of(prof));

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto()
                .active(false).reason(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.updateProfessorStatus(cohortId, targetProfAssignmentId, req));

        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void getParticipants_passesStatusGroupAndSearchWordsToTheFilter() {
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        CohortParticipantFilter expected = new CohortParticipantFilter(
                cohortId, "STUDENT", List.of("VALIDATED"), groupId, false, List.of("perez", "juan"), List.of(), List.of());
        when(cohortParticipantRepository.findParticipants(eq(expected), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getParticipants(cohortId,
                new CohortParticipantQuery("STUDENT", "  PÉREZ   Juan perez ", List.of(" validated "), groupId, false, null),
                PageRequest.of(0, 10));

        verify(cohortParticipantRepository).findParticipants(expected, PageRequest.of(0, 10));
    }

    @Test
    void getParticipants_rejectsUnknownStatus() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getParticipants(cohortId,
                        new CohortParticipantQuery("STUDENT", null, List.of("APPROVED"), null, false, null), PageRequest.of(0, 10)));

        assertEquals(400, ex.getStatusCode().value());
        verify(cohortParticipantRepository, never()).findParticipants(any(), any());
    }

    @Test
    void toSearchTokens_stripsAccentsAndSplitsWords() {
        assertEquals(List.of("nunez", "maria", "jose"),
                CohortParticipantService.toSearchTokens(" Núñez  MARÍA\tJosé "));
        assertTrue(CohortParticipantService.toSearchTokens("   ").isEmpty());
        assertTrue(CohortParticipantService.toSearchTokens(null).isEmpty());
    }

    @Test
    void locateParticipant_returnsPageAndIndexOfTheUser() {
        UUID target = UUID.randomUUID();
        List<CohortParticipantView> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            CohortParticipantView row = org.mockito.Mockito.mock(CohortParticipantView.class);
            when(row.getUserId()).thenReturn(i == 5 ? target : UUID.randomUUID());
            rows.add(row);
        }
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortParticipantRepository.findAllParticipants(filter("STUDENT"))).thenReturn(rows);

        CohortParticipantFocusDto focus = service.locateParticipant(cohortId, roleQuery("STUDENT"), target, 2);

        assertTrue(focus.getFound());
        assertEquals(2, focus.getPage());
        assertEquals(1, focus.getIndex());
    }

    @Test
    void locateParticipant_reportsNotFoundWithoutPosition() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortParticipantRepository.findAllParticipants(filter(null))).thenReturn(List.of());

        CohortParticipantFocusDto focus = service.locateParticipant(
                cohortId, CohortParticipantQuery.none(), UUID.randomUUID(), 10);

        assertFalse(focus.getFound());
        assertNull(focus.getPage());
        assertNull(focus.getIndex());
    }

    @Test
    void locateParticipant_checksAccessLikeTheList() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.locateParticipant(cohortId, roleQuery("STUDENT"), UUID.randomUUID(), 10));

        assertEquals(403, ex.getStatusCode().value());
        verify(cohortParticipantRepository, never()).findAllParticipants(any());
    }

    @Test
    void nameOrderReadsTheWholeFilteredListAndCutsThePage() {
        allowGestor();
        CohortParticipantView zapata = row("STUDENT", "zapata@test.com", UUID.randomUUID());
        CohortParticipantView alonso = row("STUDENT", "alonso@test.com", UUID.randomUUID());
        CohortParticipantView professor = row("PROFESSOR", "prof@test.com", UUID.randomUUID());
        when(cohortParticipantRepository.findAllParticipants(filter(null)))
                .thenReturn(List.of(professor, zapata, alonso));
        when(usersProfileClient.fetchProfilesByEmails(any(), any())).thenReturn(List.of(
                account("zapata@test.com", "Pedro", "Zapata"),
                account("alonso@test.com", "Ana", "Alonso"),
                account("prof@test.com", "Bea", "Acosta")));

        Page<CohortParticipantDto> page = service.getParticipants(
                cohortId, sortQuery("NAME"), PageRequest.of(1, 1));

        assertEquals(3, page.getTotalElements());
        assertEquals("Zapata", page.getContent().getFirst().getLastName());
        verify(cohortParticipantRepository, never()).findParticipants(any(), any());
        // The whole cohort goes in one batch; nobody is looked up one by one.
        verify(usersProfileClient).fetchProfilesByEmails(any(), any());
        verify(usersProfileClient, never()).fetchProfile(any(), any());
    }

    @Test
    void focusMovesToThePageOfTheUserInTheRequestedOrder() {
        allowGestor();
        UUID target = UUID.randomUUID();
        CohortParticipantView first = row("STUDENT", "a@test.com", UUID.randomUUID());
        CohortParticipantView second = row("STUDENT", "b@test.com", UUID.randomUUID());
        CohortParticipantView focused = row("STUDENT", "c@test.com", target);
        when(cohortParticipantRepository.findAllParticipants(filter(null)))
                .thenReturn(List.of(focused, first, second));
        when(usersProfileClient.fetchProfilesByEmails(any(), any())).thenReturn(List.of(
                account("a@test.com", "A", "Alba"),
                account("b@test.com", "B", "Bravo"),
                account("c@test.com", "C", "Cruz")));

        CohortParticipantsPage result = service.getParticipantsPage(
                cohortId, sortQuery("NAME"), PageRequest.of(0, 2), target);

        assertTrue(result.focus().getFound());
        assertEquals(1, result.focus().getPage());
        assertEquals(0, result.focus().getIndex());
        assertEquals(1, result.page().getNumber());
        assertEquals(target, result.page().getContent().getFirst().getUserId());
        // Read and ordered once for both the focus and the page.
        verify(cohortParticipantRepository).findAllParticipants(filter(null));
    }

    @Test
    void focusInTheStoredOrderReadsOnlyThatPageFromTheDatabase() {
        allowGestor();
        UUID target = UUID.randomUUID();
        CohortParticipantView other = row("STUDENT", "a@test.com", UUID.randomUUID());
        CohortParticipantView focused = row("STUDENT", "b@test.com", target);
        when(cohortParticipantRepository.findAllParticipants(filter(null))).thenReturn(List.of(other, focused));
        when(cohortParticipantRepository.findParticipants(filter(null), PageRequest.of(1, 1)))
                .thenReturn(new PageImpl<>(List.of(focused), PageRequest.of(1, 1), 2));

        CohortParticipantsPage result = service.getParticipantsPage(
                cohortId, CohortParticipantQuery.none(), PageRequest.of(0, 1), target);

        assertEquals(1, result.focus().getPage());
        assertEquals(1, result.page().getNumber());
        assertEquals(2, result.page().getTotalElements());
    }

    @Test
    void searchAlsoKeepsTheAccountsWhoseNameMatches() {
        allowGestor();
        UUID staffId = UUID.randomUUID();
        when(nameSearch.matching(cohortId, "ana")).thenReturn(
                new UsersDirectoryClient.Matches(List.of("ana@test.com"), List.of(staffId)));
        CohortParticipantFilter expected = new CohortParticipantFilter(
                cohortId, null, List.of("PENDING", "VALIDATED"), null, true, List.of("ana"),
                List.of("ana@test.com"), List.of(staffId));
        when(cohortParticipantRepository.findParticipants(eq(expected), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getParticipants(cohortId, new CohortParticipantQuery(
                null, "ana", List.of("pending", "VALIDATED", "pending"), null, true, null), PageRequest.of(0, 10));

        verify(cohortParticipantRepository).findParticipants(eq(expected), any(Pageable.class));
    }

    @Test
    void rejectsAnUnknownOrderBeforeReading() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getParticipants(cohortId, sortQuery("AGE"), PageRequest.of(0, 10)));

        assertEquals(400, ex.getStatusCode().value());
        verify(cohortParticipantRepository, never()).findAllParticipants(any());
    }

    private void allowGestor() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
    }

    private static CohortParticipantView row(String role, String email, UUID userId) {
        CohortParticipantView row = org.mockito.Mockito.mock(CohortParticipantView.class,
                org.mockito.Mockito.withSettings().strictness(org.mockito.quality.Strictness.LENIENT));
        when(row.getId()).thenReturn(UUID.randomUUID());
        when(row.getUserId()).thenReturn(userId);
        when(row.getRole()).thenReturn(role);
        when(row.getEmail()).thenReturn(email);
        when(row.getStatus()).thenReturn("VALIDATED");
        return row;
    }

    private static ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto account(
            String email, String firstName, String lastName) {
        return new ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto(UUID.randomUUID(), email,
                firstName, lastName, firstName + " " + lastName, "STUDENT", "ACTIVE", null, "REGISTERED");
    }

    private static CohortParticipantQuery sortQuery(String sort) {
        return new CohortParticipantQuery(null, null, null, null, false, sort);
    }

    private CohortParticipantFilter filter(String role) {
        return new CohortParticipantFilter(cohortId, role, List.of(), null, false, List.of(), List.of(), List.of());
    }

    private static CohortParticipantQuery roleQuery(String role) {
        return new CohortParticipantQuery(role, null, null, null, false, null);
    }

    private CohortGroup group(CourseCohort cohort, String name) {
        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setCourseCohort(cohort);
        group.setName(name);
        group.setActive(true);
        return group;
    }
}
