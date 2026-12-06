package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.ChangeParticipantRoleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCohortProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortParticipantRoleManagerTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;
    @Mock
    private CourseCohortProfessorRepository professorRepository;
    @Mock
    private CohortGroupMemberRepository cohortGroupMemberRepository;
    @Mock
    private CohortMembershipResolver membershipResolver;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private CohortParticipantDtoBuilder dtoBuilder;
    @Mock
    private CalibrationDueNotifier calibrationDue;
    @Mock
    private ProfessorUnassignedEventPublisher professorUnassignedEvents;
    @Mock
    private EnrollmentEventPublisher enrollmentEvents;
    @Mock
    private EnrollmentWithdrawalRepository withdrawalRepository;
    @Mock
    private UsersProfileClient usersProfileClient;

    private CohortParticipantRoleManager roleManager;

    private CourseCohort cohort;
    private UUID cohortId;
    private UUID actorUserId;
    private UUID studentUserId;
    private UUID professorUserId;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(membershipResolver.canManageAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isGestor() || currentUserProvider.isAdmin());
        roleManager = new CohortParticipantRoleManager(
                enrollmentRepository,
                professorRepository,
                cohortGroupMemberRepository,
                membershipResolver,
                currentUserProvider,
                dtoBuilder,
                calibrationDue,
                professorUnassignedEvents,
                enrollmentEvents,
                withdrawalRepository
        );

        cohortId = UUID.randomUUID();
        actorUserId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();
        professorUserId = UUID.randomUUID();

        cohort = CourseCohort.builder()
                .id(cohortId)
                .active(true)
                .build();
    }

    @Test
    void changeParticipantRole_validatesNullRequestAndRole() {
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, UUID.randomUUID(), null, usersProfileClient));
        assertEquals(HttpStatus.BAD_REQUEST, ex1.getStatusCode());

        ChangeParticipantRoleRequestDto reqEmpty = new ChangeParticipantRoleRequestDto();
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, UUID.randomUUID(), reqEmpty, usersProfileClient));
        assertEquals(HttpStatus.BAD_REQUEST, ex2.getStatusCode());
    }

    @Test
    void changeParticipantRole_throwsNotFoundWhenNeitherEnrollmentNorProfessorFound() {
        UUID partId = UUID.randomUUID();
        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.PROFESSOR);

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(partId)).thenReturn(Optional.empty());
        when(professorRepository.findById(partId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, partId, req, usersProfileClient));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_PARTICIPANT_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void changeParticipantRole_throwsBadRequestWhenActorModifiesOwnRole() {
        UUID partId = UUID.randomUUID();
        Enrollment ownEnrollment = Enrollment.builder()
                .id(partId)
                .courseCohort(cohort)
                .studentId(actorUserId)
                .active(true)
                .build();

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.PROFESSOR);

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(partId)).thenReturn(Optional.of(ownEnrollment));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, partId, req, usersProfileClient));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Users cannot modify their own role", ex.getReason());
    }

    @Test
    void changeParticipantRole_hierarchyForbiddenCases() {
        UUID enrollId = UUID.randomUUID();
        Enrollment enroll = Enrollment.builder()
                .id(enrollId)
                .courseCohort(cohort)
                .studentId(studentUserId)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollId)).thenReturn(Optional.of(enroll));

        // Case 1: Actor is student/unknown (lacks permissions)
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ChangeParticipantRoleRequestDto reqToProf = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.PROFESSOR);
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, enrollId, reqToProf, usersProfileClient));
        assertEquals(HttpStatus.FORBIDDEN, ex1.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) ex1).getCode());

        // Case 2: Actor is PROFESSOR trying to grant GESTOR
        CohortMembership profMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, true);
        when(membershipResolver.getMembership(cohortId)).thenReturn(profMembership);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);

        ChangeParticipantRoleRequestDto reqToGestor = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.GESTOR);
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, enrollId, reqToGestor, usersProfileClient));
        assertEquals(HttpStatus.FORBIDDEN, ex2.getStatusCode());
        assertEquals("PROFESSOR cannot grant GESTOR role", ex2.getReason());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) ex2).getCode());
    }

    @Test
    void globalReadMembershipWithoutTeachingAssignmentCannotChangeParticipantRoles() {
        UUID enrollmentId = UUID.randomUUID();
        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .courseCohort(cohort)
                .studentId(studentUserId)
                .active(true)
                .build();
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(membershipResolver.getMembership(cohortId)).thenReturn(new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR_READ_ONLY, true, true));
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(false);

        ChangeParticipantRoleRequestDto request = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.PROFESSOR);
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, enrollmentId, request, usersProfileClient));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) exception).getCode());
    }

    @Test
    void changeParticipantRole_professorModifyingGestorIsForbidden() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor gestorProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profId)).thenReturn(Optional.of(gestorProf));

        when(currentUserProvider.isGestor()).thenReturn(false);
        CohortMembership profMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(profMembership);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.STUDENT);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, profId, req, usersProfileClient));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals("PROFESSOR cannot modify GESTOR users", ex.getReason());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) ex).getCode());
    }

    @Test
    void changeParticipantRole_transitionToStudentSuccess() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor readOnlyProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .institutionalEmail("usuario157@example.com")
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profId)).thenReturn(Optional.of(readOnlyProf));
        when(currentUserProvider.isGestor()).thenReturn(true);

        when(enrollmentRepository.findFirstByCourseCohortIdAndStudentId(cohortId, professorUserId))
                .thenReturn(Optional.empty());
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortParticipantDto dto = new CohortParticipantDto();
        when(dtoBuilder.buildStudentDto(any(Enrollment.class), nullable(CohortGroup.class), eq(usersProfileClient))).thenReturn(dto);

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.STUDENT);
        CohortParticipantDto res = roleManager.changeParticipantRole(cohort, profId, req, usersProfileClient);

        assertNotNull(res);
        verify(professorRepository).save(readOnlyProf);
        verify(enrollmentRepository).save(any(Enrollment.class));
        verify(calibrationDue).notifyIfDue(cohort);
        verify(enrollmentEvents).studentEnrolled(argThat(enrollment ->
                enrollment.getStatus() == EnrollmentStatus.VALIDATED
                        && professorUserId.equals(enrollment.getStudentId())));
    }

    @Test
    void changeParticipantRole_transitionToStudentRevalidatesAnOldRejectedEnrollment() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor readOnlyProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(true)
                .build();
        Enrollment oldRequest = Enrollment.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .studentId(professorUserId)
                .status(EnrollmentStatus.REJECTED)
                .active(false)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profId)).thenReturn(Optional.of(readOnlyProf));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findFirstByCourseCohortIdAndStudentId(cohortId, professorUserId))
                .thenReturn(Optional.of(oldRequest));
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildStudentDto(any(Enrollment.class), nullable(CohortGroup.class), eq(usersProfileClient)))
                .thenReturn(new CohortParticipantDto());

        roleManager.changeParticipantRole(cohort, profId,
                new ChangeParticipantRoleRequestDto().newRole(CohortParticipantRoleDto.STUDENT), usersProfileClient);

        assertTrue(oldRequest.isActive());
        assertEquals(EnrollmentStatus.VALIDATED, oldRequest.getStatus());
        verify(enrollmentEvents).studentEnrolled(oldRequest);
    }

    @Test
    void changeParticipantRole_transitionToStudentDemotingLastTitularThrowsConflict() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor titularProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profId)).thenReturn(Optional.of(titularProf));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any()))
                .thenReturn(1L);

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.STUDENT);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.changeParticipantRole(cohort, profId, req, usersProfileClient));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("Cannot demote the last active person in charge of the cohort", ex.getReason());
        assertEquals(CourseErrorCodeDto.COURSE_LAST_TITULAR_PROFESSOR, ((CourseException) ex).getCode());
    }

    @Test
    void changeParticipantRole_transitionToTeachingStaffSuccess() {
        UUID enrollId = UUID.randomUUID();
        Enrollment enroll = Enrollment.builder()
                .id(enrollId)
                .courseCohort(cohort)
                .studentId(studentUserId)
                .institutionalEmail("usuario122@example.com")
                .active(true)
                .build();

        CohortGroupMember member = CohortGroupMember.builder()
                .id(UUID.randomUUID())
                .enrollment(enroll)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollId)).thenReturn(Optional.of(enroll));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollId)).thenReturn(List.of(member));
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, studentUserId))
                .thenReturn(Optional.empty());
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortParticipantDto dto = new CohortParticipantDto();
        when(dtoBuilder.buildProfessorDto(any(), eq(CohortParticipantRoleDto.PROFESSOR), eq(usersProfileClient)))
                .thenReturn(dto);

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.PROFESSOR);
        CohortParticipantDto res = roleManager.changeParticipantRole(cohort, enrollId, req, usersProfileClient);

        assertNotNull(res);
        verify(enrollmentRepository).save(enroll);
        verify(cohortGroupMemberRepository).saveAll(any());
        verify(professorRepository).save(any(CourseCohortProfessor.class));
        verify(calibrationDue).notifyIfDue(cohort);
        verify(professorUnassignedEvents).professorAssigned(eq(cohort), any(CourseCohortProfessor.class), eq(actorUserId));
        // The enrollment was never validated: nobody counted the person as a student.
        verify(withdrawalRepository, never()).save(any());
        verify(enrollmentEvents, never()).studentUnenrolled(any());
    }

    @Test
    void changeParticipantRole_validatedStudentMovedToStaffIsWithdrawnAndAnnounced() {
        UUID enrollId = UUID.randomUUID();
        Enrollment enroll = Enrollment.builder()
                .id(enrollId)
                .courseCohort(cohort)
                .studentId(studentUserId)
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollId)).thenReturn(Optional.of(enroll));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.save(enroll)).thenReturn(enroll);
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollId)).thenReturn(List.of());
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, studentUserId))
                .thenReturn(Optional.empty());
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(withdrawalRepository.save(any(EnrollmentWithdrawal.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), eq(CohortParticipantRoleDto.PROFESSOR), eq(usersProfileClient)))
                .thenReturn(new CohortParticipantDto());

        roleManager.changeParticipantRole(cohort, enrollId,
                new ChangeParticipantRoleRequestDto().newRole(CohortParticipantRoleDto.PROFESSOR), usersProfileClient);

        assertFalse(enroll.isActive());
        verify(withdrawalRepository).save(argThat(withdrawal -> withdrawal.getEnrollment() == enroll
                && actorUserId.equals(withdrawal.getPerformedByUser())));
        verify(enrollmentEvents).studentUnenrolled(any(EnrollmentWithdrawal.class));
    }

    @Test
    void updateProfessorStatus_validatesMissingTarget() {
        UUID unknownProfId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(professorRepository.findByIdAndCourseCohortId(unknownProfId, cohortId)).thenReturn(Optional.empty());
        when(professorRepository.findFirstByCourseCohortIdAndProfessorId(cohortId, unknownProfId)).thenReturn(Optional.empty());

        UpdateCohortProfessorRequestDto req = new UpdateCohortProfessorRequestDto().active(true);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, unknownProfId, req, usersProfileClient));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_TEACHING_ASSIGNMENT_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void updateProfessorStatus_activationCases() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor inactiveProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(false)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(professorRepository.findByIdAndCourseCohortId(profId, cohortId)).thenReturn(Optional.of(inactiveProf));

        // Already active check
        inactiveProf.setActive(true);
        UpdateCohortProfessorRequestDto reqActivate = new UpdateCohortProfessorRequestDto().active(true);
        ResponseStatusException exConflict = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, profId, reqActivate, usersProfileClient));
        assertEquals(HttpStatus.CONFLICT, exConflict.getStatusCode());

        // Activation hierarchy check (actor is student / lacks permissions)
        inactiveProf.setActive(false);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException exForbidden = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, profId, reqActivate, usersProfileClient));
        assertEquals(HttpStatus.FORBIDDEN, exForbidden.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) exForbidden).getCode());

        // Activation successful by gestor
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), any(), eq(usersProfileClient))).thenReturn(new CohortParticipantDto());

        CohortParticipantDto activated = roleManager.updateProfessorStatus(cohort, profId, reqActivate, usersProfileClient);
        assertNotNull(activated);
        assertTrue(inactiveProf.isActive());
    }

    @Test
    void updateProfessorStatus_withdrawalCases() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor titularProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(professorRepository.findByIdAndCourseCohortId(profId, cohortId)).thenReturn(Optional.of(titularProf));

        UpdateCohortProfessorRequestDto reqWithdraw = new UpdateCohortProfessorRequestDto().active(false);

        // Self-withdrawal is forbidden
        when(currentUserProvider.getUserId()).thenReturn(professorUserId);
        ResponseStatusException exSelf = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient));
        assertEquals(HttpStatus.BAD_REQUEST, exSelf.getStatusCode());
        assertEquals("Users cannot withdraw their own assignment", exSelf.getReason());

        // Professor cannot withdraw gestor
        CourseCohortProfessor gestorProf = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();
        when(professorRepository.findByIdAndCourseCohortId(gestorProf.getId(), cohortId))
                .thenReturn(Optional.of(gestorProf));

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(false);
        CohortMembership profMembership = new CohortMembership(
                cohortId, CohortMembershipRole.PROFESSOR, true, true);
        when(membershipResolver.getMembership(cohortId)).thenReturn(profMembership);
        when(membershipResolver.hasTeachingAssignment(cohortId, actorUserId)).thenReturn(true);

        ResponseStatusException exProfOnGestor = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, gestorProf.getId(), reqWithdraw, usersProfileClient));
        assertEquals(HttpStatus.FORBIDDEN, exProfOnGestor.getStatusCode());
        assertEquals("PROFESSOR cannot modify GESTOR users", exProfOnGestor.getReason());
        assertEquals(CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, ((CourseException) exProfOnGestor).getCode());

        // Professor withdrawing titular professor when titular count > 1 succeeds
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any()))
                .thenReturn(2L);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), any(), eq(usersProfileClient))).thenReturn(new CohortParticipantDto());

        CohortParticipantDto withdrawnByProf = roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient);
        assertNotNull(withdrawnByProf);

        // Reset titularProf to active for subsequent tests
        titularProf.setActive(true);

        // Gestor withdrawing last titular professor throws conflict
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any()))
                .thenReturn(1L);

        ResponseStatusException exLastTitular = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient));
        assertEquals(HttpStatus.CONFLICT, exLastTitular.getStatusCode());
        assertEquals("Cannot withdraw the last active person in charge of the cohort", exLastTitular.getReason());

        // Gestor withdrawing when titular count > 1 succeeds
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any()))
                .thenReturn(2L);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), any(), eq(usersProfileClient))).thenReturn(new CohortParticipantDto());

        CohortParticipantDto withdrawn = roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient);
        assertNotNull(withdrawn);
        verify(professorUnassignedEvents, atLeastOnce()).professorUnassigned(cohort, titularProf.getProfessorId(), actorUserId);
        verify(calibrationDue, atLeastOnce()).notifyIfDue(cohort);
    }

    @Test
    void updateProfessorStatus_withdrawingLastGestorThrowsConflict() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor gestorProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.findByIdAndCourseCohortId(profId, cohortId)).thenReturn(Optional.of(gestorProf));
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId), any()))
                .thenReturn(1L);

        UpdateCohortProfessorRequestDto reqWithdraw = new UpdateCohortProfessorRequestDto().active(false);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_LAST_TITULAR_PROFESSOR, ((CourseException) ex).getCode());
        assertTrue(gestorProf.isActive());
    }

    @Test
    void updateProfessorStatus_countsGestorAndProfessorAsPeopleInCharge() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor titularProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.findByIdAndCourseCohortId(profId, cohortId)).thenReturn(Optional.of(titularProf));
        // The last professor plus the GESTOR of the course.
        when(professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(eq(cohortId),
                argThat(roles -> roles.containsAll(
                        Set.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR))
                        && !roles.contains(CohortProfessorRole.PROFESSOR_READ_ONLY))))
                .thenReturn(2L);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), any(), eq(usersProfileClient))).thenReturn(new CohortParticipantDto());

        UpdateCohortProfessorRequestDto reqWithdraw = new UpdateCohortProfessorRequestDto().active(false);
        CohortParticipantDto withdrawn = roleManager.updateProfessorStatus(cohort, profId, reqWithdraw, usersProfileClient);

        assertNotNull(withdrawn);
        assertFalse(titularProf.isActive());
    }

    @Test
    void changeParticipantRole_promotingLastProfessorToGestorKeepsThemInCharge() {
        UUID profId = UUID.randomUUID();
        CourseCohortProfessor titularProf = CourseCohortProfessor.builder()
                .id(profId)
                .courseCohort(cohort)
                .professorId(professorUserId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        when(currentUserProvider.getUserId()).thenReturn(actorUserId);
        when(enrollmentRepository.findByIdAndActiveTrue(profId)).thenReturn(Optional.empty());
        when(professorRepository.findById(profId)).thenReturn(Optional.of(titularProf));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(professorRepository.save(any(CourseCohortProfessor.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dtoBuilder.buildProfessorDto(any(), eq(CohortParticipantRoleDto.GESTOR), eq(usersProfileClient)))
                .thenReturn(new CohortParticipantDto());

        ChangeParticipantRoleRequestDto req = new ChangeParticipantRoleRequestDto()
                .newRole(CohortParticipantRoleDto.GESTOR);
        CohortParticipantDto res = roleManager.changeParticipantRole(cohort, profId, req, usersProfileClient);

        assertNotNull(res);
        assertEquals(CohortProfessorRole.GESTOR, titularProf.getRole());
        verify(professorRepository, never()).countByCourseCohortIdAndRoleInAndActiveTrue(any(), any());
    }
}
