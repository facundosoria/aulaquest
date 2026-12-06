package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCohortGroupRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionConditionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortGroupServiceTest {

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CohortGroupRepository cohortGroupRepository;

    @Mock
    private CohortGroupMemberRepository cohortGroupMemberRepository;

    @Mock
    private ContentRestrictionConditionRepository contentRestrictionConditionRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private CurrentUserProvider currentUserProvider;

    private CohortGroupService service;
    private UUID cohortId;
    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(membershipResolver.canManageAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isGestor() || currentUserProvider.isAdmin());
        org.mockito.Mockito.lenient().when(membershipResolver.canReadAnyCohort())
                .thenAnswer(invocation -> currentUserProvider.isAdmin());
        service = new CohortGroupService(courseCohortRepository, cohortGroupRepository,
                cohortGroupMemberRepository, contentRestrictionConditionRepository,
                membershipResolver, currentUserProvider);
        cohortId = UUID.randomUUID();
        cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
    }

    @Test
    void createsTrimmedGroupInActiveCohort() {
        UUID actorId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(currentUserProvider.getUserId()).thenReturn(actorId);
        when(cohortGroupRepository.save(any(CohortGroup.class))).thenAnswer(invocation -> {
            CohortGroup saved = invocation.getArgument(0);
            saved.setId(groupId);
            return saved;
        });

        CohortGroupDto result = service.create(cohortId,
                new CreateCohortGroupRequestDto().name("  Comisión 2W2  "));

        assertEquals(groupId, result.getId());
        assertEquals(cohortId, result.getCourseCohortId());
        assertEquals("Comisión 2W2", result.getName());
        verify(cohortGroupRepository).existsByCourseCohortIdAndNameIgnoreCaseAndActiveTrue(
                cohortId, "Comisión 2W2");
    }

    @Test
    void rejectsCreationWhenCohortIsNotActive() {
        cohort.setStatus(CohortStatus.DRAFT);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("Comisión 2W2")));

        assertEquals(409, exception.getStatusCode().value());
    }

    @Test
    void rejectsCreationWhenCohortIsArchived() {
        cohort.setStatus(CohortStatus.ARCHIVED);
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("Comisión 2W2")));

        assertEquals(409, exception.getStatusCode().value());
        assertTrue(exception.getReason().contains("archived"));
    }

    @Test
    void rejectsDuplicateNameInSameCohort() {
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.existsByCourseCohortIdAndNameIgnoreCaseAndActiveTrue(cohortId, "Comisión A"))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("Comisión A")));

        assertEquals(409, exception.getStatusCode().value());
    }

    @Test
    void rejectsBlankOrOversizedName() {
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);

        assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("   ")));

        assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("x".repeat(101))));
    }

    @Test
    void allowsTeacherWithWriteAccessToCreateGroup() {
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR, true, true));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(cohortGroupRepository.save(any(CohortGroup.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CohortGroupDto result = service.create(cohortId, new CreateCohortGroupRequestDto().name("Grupo 1"));

        assertEquals("Grupo 1", result.getName());
    }

    @Test
    void rejectsUserWithoutWritePermissions() {
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("Comisión A")));

        assertEquals(403, exception.getStatusCode().value());
        assertTrue(exception.getReason().contains("permissions"));
    }

    @Test
    void rejectsCreateWhenUserHasOnlyReadAuthority() {
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
                service.create(cohortId, new CreateCohortGroupRequestDto().name("Comisión A")));

        assertEquals(403, exception.getStatusCode().value());
    }

    @Test
    void updatesGroupNameSuccessfully() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);
        group.setName("Nombre Viejo");
        group.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.of(group));
        when(cohortGroupRepository.existsByCourseCohortIdAndNameIgnoreCaseAndIdNotAndActiveTrue(
                cohortId, "Nuevo Nombre", groupId)).thenReturn(false);
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(cohortGroupRepository.save(any(CohortGroup.class))).thenAnswer(i -> i.getArgument(0));

        CohortGroupDto updated = service.update(cohortId, groupId,
                new CreateCohortGroupRequestDto().name("  Nuevo Nombre  "));

        assertEquals("Nuevo Nombre", updated.getName());
        assertEquals(groupId, updated.getId());
    }

    @Test
    void rejectsUpdateWhenCohortIsArchived() {
        UUID groupId = UUID.randomUUID();
        cohort.setStatus(CohortStatus.ARCHIVED);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("Nuevo Nombre")));

        assertEquals(409, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("archived"));
    }

    @Test
    void rejectsUpdateWhenUserHasOnlyReadAuthority() {
        UUID groupId = UUID.randomUUID();

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("Nuevo Nombre")));

        assertEquals(403, ex.getStatusCode().value());
    }

    @Test
    void updatesGroupNameThrowsConflictWhenNameAlreadyExists() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);
        group.setName("Nombre Viejo");
        group.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.of(group));
        when(cohortGroupRepository.existsByCourseCohortIdAndNameIgnoreCaseAndIdNotAndActiveTrue(
                cohortId, "Existente", groupId)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("Existente")));

        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void deletesGroupAndDeactivatesMemberships() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);
        group.setName("Grupo a borrar");
        group.setActive(true);

        CohortGroupMember member = new CohortGroupMember();
        member.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.of(group));
        when(contentRestrictionConditionRepository.existsActiveByCohortGroupId(groupId)).thenReturn(false);
        when(cohortGroupMemberRepository.findAllByCohortGroupIdAndActiveTrue(groupId))
                .thenReturn(List.of(member));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());

        service.delete(cohortId, groupId);

        assertFalse(group.isActive());
        assertFalse(member.isActive());
        verify(cohortGroupRepository).save(group);
        verify(cohortGroupMemberRepository).saveAll(List.of(member));
    }

    @Test
    void rejectsDeleteWhenCohortIsArchived() {
        UUID groupId = UUID.randomUUID();
        cohort.setStatus(CohortStatus.ARCHIVED);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.delete(cohortId, groupId));

        assertEquals(409, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("archived"));
    }

    @Test
    void rejectsDeleteWhenGroupIsInActiveContentRestriction() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);
        group.setName("Grupo con restricción");
        group.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.of(group));
        when(contentRestrictionConditionRepository.existsActiveByCohortGroupId(groupId)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.delete(cohortId, groupId));

        assertEquals(409, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("restriction"));
    }

    @Test
    void rejectsDeleteWhenUserHasOnlyReadAuthority() {
        UUID groupId = UUID.randomUUID();

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.delete(cohortId, groupId));

        assertEquals(403, ex.getStatusCode().value());
    }

    @Test
    void allowsListWhenUserHasOnlyReadAuthority() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(true);
        when(cohortGroupRepository.findAllByCourseCohortIdAndActiveTrueOrderByNameAsc(cohortId))
                .thenReturn(List.of());

        List<CohortGroupDto> groups = service.list(cohortId);

        assertTrue(groups.isEmpty());
    }

    @Test
    void rejectsListWhenUserIsStudent() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.enrollment.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.groups.read")).thenReturn(false);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.STUDENT, true, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.list(cohortId));

        assertEquals(403, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("permissions"));
    }

    @Test
    void allowsListWhenUserIsProfessor() {
        CohortGroup group = new CohortGroup();
        group.setId(UUID.randomUUID());
        group.setCourseCohort(cohort);
        group.setName("Comisión 1");
        group.setActive(true);

        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
        when(currentUserProvider.hasAuthority("course.sections.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.enrollment.read")).thenReturn(false);
        when(currentUserProvider.hasAuthority("course.groups.read")).thenReturn(false);
        when(currentUserProvider.isGestor()).thenReturn(false);
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortMembershipRole.PROFESSOR, true, true));
        when(cohortGroupRepository.findAllByCourseCohortIdAndActiveTrueOrderByNameAsc(cohortId))
                .thenReturn(List.of(group));

        List<CohortGroupDto> groups = service.list(cohortId);

        assertEquals(1, groups.size());
        assertEquals("Comisión 1", groups.get(0).getName());
    }

    @Test
    void rejectsUpdateWhenCohortNotFound() {
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("Nuevo Nombre")));

        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    void rejectsUpdateWhenGroupNotFound() {
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("Nuevo Nombre")));

        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    void rejectsUpdateWhenNameIsBlankOrOversized() {
        UUID groupId = UUID.randomUUID();
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        group.setCourseCohort(cohort);
        group.setName("Nombre");
        group.setActive(true);

        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.of(group));

        assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("   ")));

        assertThrows(ResponseStatusException.class, () ->
                service.update(cohortId, groupId, new CreateCohortGroupRequestDto().name("x".repeat(101))));
    }

    @Test
    void rejectsDeleteWhenCohortNotFound() {
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.delete(cohortId, groupId));

        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    void rejectsDeleteWhenGroupNotFound() {
        UUID groupId = UUID.randomUUID();
        when(courseCohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.isGestor()).thenReturn(true);
        when(cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId))
                .thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.delete(cohortId, groupId));

        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    void rejectsListWhenCohortNotFound() {
        when(courseCohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.list(cohortId));

        assertEquals(404, ex.getStatusCode().value());
    }
}
