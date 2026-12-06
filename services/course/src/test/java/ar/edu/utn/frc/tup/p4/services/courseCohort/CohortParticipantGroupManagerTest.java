package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.SyncParticipantGroupsRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortParticipantGroupManagerTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CohortGroupRepository cohortGroupRepository;

    @Mock
    private CohortGroupMemberRepository cohortGroupMemberRepository;

    @Mock
    private StudentGroupChangedEventPublisher groupChangedEvents;

    @Mock
    private UsersProfileClient usersProfileClient;

    private CohortParticipantDtoBuilder dtoBuilder;

    private CohortParticipantGroupManager groupManager;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID actorUserId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(membershipResolver.canManageAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isGestor() || currentUserProvider.isAdmin());
        CohortParticipantProfileEnricher profileEnricher = new CohortParticipantProfileEnricher();
        dtoBuilder = new CohortParticipantDtoBuilder(profileEnricher);
        groupManager = new CohortParticipantGroupManager(
                enrollmentRepository,
                courseCohortRepository,
                membershipResolver,
                currentUserProvider,
                cohortGroupRepository,
                cohortGroupMemberRepository,
                dtoBuilder,
                groupChangedEvents);
    }

    @Test
    void assignParticipantGroup_throwsNotFoundWhenCohortDoesNotExist() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                groupManager.assignParticipantGroup(cohortId, UUID.randomUUID(), new AssignParticipantGroupRequestDto(), usersProfileClient));

        assertEquals(404, ex.getStatusCode().value());
        assertEquals("Course Cohort not found", ex.getReason());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void assignParticipantGroup_throwsBadRequestWhenStatusNotValidated() {
        UUID enrollmentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setCourseCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.PENDING);
        enrollment.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));

        AssignParticipantGroupRequestDto req = new AssignParticipantGroupRequestDto();
        req.cohortGroupId(UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                groupManager.assignParticipantGroup(cohortId, enrollmentId, req, usersProfileClient));

        assertEquals(400, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("Cannot assign a group to a student with enrollment status PENDING"));
        assertEquals(CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE, ((CourseException) ex).getCode());
    }

    @Test
    void assignParticipantGroup_success() {
        UUID enrollmentId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setCourseCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setName("Comision 1");
        group.setCourseCohort(cohort);
        group.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findById(groupId)).thenReturn(Optional.of(group));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId)).thenReturn(new ArrayList<>());
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);

        AssignParticipantGroupRequestDto req = new AssignParticipantGroupRequestDto().cohortGroupId(groupId);
        CohortParticipantDto result = groupManager.assignParticipantGroup(cohortId, enrollmentId, req, usersProfileClient);

        assertNotNull(result);
        assertEquals(groupId, result.getGroupId());
        assertEquals("Comision 1", result.getGroupName());
        verify(cohortGroupMemberRepository).save(any(CohortGroupMember.class));
    }

    @Test
    void removeParticipantGroup_success() {
        UUID enrollmentId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setCourseCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);

        CohortGroupMember member = new CohortGroupMember();
        member.setCohortGroup(group);
        member.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupMemberRepository.findByCohortGroupIdAndEnrollmentIdAndActiveTrue(groupId, enrollmentId))
                .thenReturn(Optional.of(member));
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);

        CohortParticipantDto result = groupManager.removeParticipantGroup(cohortId, enrollmentId, groupId, usersProfileClient);

        assertNotNull(result);
        assertTrue(!member.isActive());
        verify(cohortGroupMemberRepository).saveAndFlush(member);
    }

    @Test
    void syncParticipantGroups_success() {
        UUID enrollmentId = UUID.randomUUID();
        UUID g1Id = UUID.randomUUID();
        UUID g2Id = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setCourseCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setActive(true);

        CohortGroup g1 = new CohortGroup();
        g1.setId(g1Id);
        g1.setCourseCohort(cohort);
        g1.setActive(true);

        CohortGroup g2 = new CohortGroup();
        g2.setId(g2Id);
        g2.setCourseCohort(cohort);
        g2.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(enrollmentRepository.findByIdAndActiveTrue(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(cohortGroupRepository.findAllById(List.of(g1Id, g2Id))).thenReturn(List.of(g1, g2));
        when(cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollmentId)).thenReturn(new ArrayList<>());
        when(currentUserProvider.getUserId()).thenReturn(actorUserId);

        SyncParticipantGroupsRequestDto req = new SyncParticipantGroupsRequestDto().cohortGroupIds(List.of(g1Id, g2Id));
        CohortParticipantDto result = groupManager.syncParticipantGroups(cohortId, enrollmentId, req, usersProfileClient);

        assertNotNull(result);
        assertEquals(2, result.getGroups().size());
    }

    @Test
    void enrichWithGroups_enrichesMatchingStudents() {
        UUID enrollmentId = UUID.randomUUID();
        CohortParticipantDto dto = new CohortParticipantDto();
        dto.setId(enrollmentId);
        dto.setRole(CohortParticipantRoleDto.STUDENT);

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setName("G1");
        group.setCourseCohort(cohort);
        group.setActive(true);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(enrollmentId);

        CohortGroupMember member = new CohortGroupMember();
        member.setEnrollment(enrollment);
        member.setCohortGroup(group);
        member.setActive(true);

        when(cohortGroupMemberRepository.findActiveByEnrollmentIds(List.of(enrollmentId)))
                .thenReturn(List.of(member));

        groupManager.enrichWithGroups(List.of(dto));

        assertEquals(1, dto.getGroups().size());
        assertEquals("G1", dto.getGroupName());
    }
}
