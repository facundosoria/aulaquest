package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Group lifecycle, name policy and deletion semantics without a database.
 */
class TeacherGitCredentialGroupServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String OWNER = "professor-1";

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    private TeacherGitCredentialGroupJpaRepository groups;

    private TeacherGitAuthorizationJpaRepository authorizations;

    private TeacherGitBootstrapJpaRepository bootstraps;

    private TeacherGitCredentialActivityRecorder activity;

    private TeacherGitCredentialGroupService service;

    @BeforeEach
    void setUp() {
        groups = mock(TeacherGitCredentialGroupJpaRepository.class);
        authorizations = mock(TeacherGitAuthorizationJpaRepository.class);
        bootstraps = mock(TeacherGitBootstrapJpaRepository.class);
        activity = mock(TeacherGitCredentialActivityRecorder.class);
        TeacherGitSerializableTransactions transactions = mock(TeacherGitSerializableTransactions.class);
        when(transactions.execute(any())).thenAnswer(invocation -> {
            Supplier<?> work = invocation.getArgument(0);
            return work.get();
        });
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION);
        service = new TeacherGitCredentialGroupService(groups, authorizations, bootstraps, activity, transactions,
                organizationAccess, Clock.fixed(NOW, ZoneOffset.UTC));
        when(groups.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(groups.countByOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(ORGANIZATION, OWNER)).thenReturn(0L);
        when(authorizations.countByGroup(any(), any(), any(), any())).thenReturn(List.of());
        when(bootstraps.countPendingByGroup(any(), any(), any(), any())).thenReturn(List.of());
    }

    @Test
    void groupListRejectsAnInvalidPageSizeOrSearchBeforeTheDatabase() {
        assertThatThrownBy(() -> service.list(OWNER, null, -1, 8))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> service.list(OWNER, null, 0, 101))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> service.list(OWNER, "x".repeat(101), 0, 8))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        verify(groups, never()).search(any(), any(), any(), any());
    }

    @Test
    void aConcurrentUniqueViolationIsTheGroupNameConflict() {
        when(groups.save(any())).thenThrow(new DataIntegrityViolationException("duplicate live name"));

        assertThatThrownBy(() -> service.create(OWNER, "Notebook"))
                .isInstanceOf(TeacherGitCredentialGroupNameConflictException.class);
    }

    @Test
    void createTrimsTheNameAndRecordsTheGroupCreatedEvent() {
        TeacherGitGroupView created = service.create(OWNER, "  Notebook  ");

        ArgumentCaptor<TeacherGitCredentialGroupEntity> saved =
                ArgumentCaptor.forClass(TeacherGitCredentialGroupEntity.class);
        verify(groups).save(saved.capture());
        assertThat(created.name()).isEqualTo("Notebook");
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(ORGANIZATION);
        assertThat(saved.getValue().getOwnerUserId()).isEqualTo(OWNER);
        verify(activity).recordGroup(eq(ORGANIZATION), eq(OWNER), eq(saved.getValue()),
                eq(TeacherGitActivityAction.GROUP_CREATED), any(), eq(NOW));
    }

    @Test
    void duplicateLiveNameIsAConflictAndCreatesNothing() {
        when(groups.existsByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(ORGANIZATION, OWNER,
                "Notebook")).thenReturn(true);

        assertThatThrownBy(() -> service.create(OWNER, "Notebook"))
                .isInstanceOf(TeacherGitCredentialGroupNameConflictException.class);
        verify(groups, never()).save(any());
    }

    @Test
    void renameToTheSameNameIsANoOpWithoutAnEvent() {
        TeacherGitCredentialGroupEntity group = group(OWNER, "Notebook");
        when(groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(group.getId(), ORGANIZATION, OWNER))
                .thenReturn(Optional.of(group));

        TeacherGitGroupView renamed = service.rename(OWNER, group.getId(), " Notebook ");

        assertThat(renamed.name()).isEqualTo("Notebook");
        verify(groups, never()).save(any());
        verify(activity, never()).recordGroup(any(), any(), any(), any(), any(), any());
    }

    @Test
    void renameRejectsAnotherLiveGroupWithTheSameName() {
        TeacherGitCredentialGroupEntity group = group(OWNER, "Notebook");
        TeacherGitCredentialGroupEntity other = group(OWNER, "Desktop");
        when(groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(group.getId(), ORGANIZATION, OWNER))
                .thenReturn(Optional.of(group));
        when(groups.findFirstByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(ORGANIZATION, OWNER,
                "Desktop")).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.rename(OWNER, group.getId(), "Desktop"))
                .isInstanceOf(TeacherGitCredentialGroupNameConflictException.class);
    }

    @Test
    void deletingALiveGroupRevokesAndCancelsWhileAnArchivedOneReturnsZero() {
        TeacherGitCredentialGroupEntity group = group(OWNER, "Notebook");
        UUID first = UUID.randomUUID();
        TeacherGitAuthorizationEntity credential = TeacherGitAuthorizationEntity.builder()
                .id(first).ownerUserId(OWNER).challengeId("challenge-1").deviceLabel("Laptop")
                .repositoryUrl("https://github.com/org/repo").tokenHash("hash").createdAt(NOW).build();
        when(groups.findByIdAndOrganizationIdAndOwnerUserId(group.getId(), ORGANIZATION, OWNER))
                .thenReturn(Optional.of(group));
        when(authorizations.findRevocableGroupIds(group.getId(), ORGANIZATION, OWNER)).thenReturn(List.of(first));
        when(authorizations.findAllById(List.of(first))).thenReturn(List.of(credential));
        when(bootstraps.cancelPendingOfGroup(OWNER, group.getId(), NOW)).thenReturn(1);

        TeacherGitRevocationResult result = service.delete(OWNER, group.getId());

        assertThat(result).isEqualTo(new TeacherGitRevocationResult(1, 1));
        assertThat(credential.getRevokedAt()).isEqualTo(NOW);
        assertThat(group.getDeletedAt()).isEqualTo(NOW);
        verify(activity).recordGroup(eq(ORGANIZATION), eq(OWNER), eq(group),
                eq(TeacherGitActivityAction.GROUP_DELETED), any(), eq(NOW));

        TeacherGitCredentialGroupEntity archived = group(OWNER, "Archived");
        archived.delete(NOW);
        when(groups.findByIdAndOrganizationIdAndOwnerUserId(archived.getId(), ORGANIZATION, OWNER))
                .thenReturn(Optional.of(archived));
        assertThat(service.delete(OWNER, archived.getId())).isEqualTo(new TeacherGitRevocationResult(0, 0));
    }

    @Test
    void anAbsentOrForeignGroupIsTheSameNotFound() {
        UUID id = UUID.randomUUID();
        when(groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(id, ORGANIZATION, OWNER))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rename(OWNER, id, "Name"))
                .isInstanceOf(TeacherGitCredentialGroupNotFoundException.class);
    }

    @Test
    void namesAndSearchLiteralsFollowTheContract() {
        assertThatThrownBy(() -> TeacherGitCredentialGroupService.requireName("   "))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitCredentialGroupService.requireName("a".repeat(81)))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitCredentialGroupService.requireName("tab\there"))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThat(TeacherGitCredentialGroupService.escapeLike("50%_off")).isEqualTo("50\\%\\_off");
    }

    private static TeacherGitCredentialGroupEntity group(String owner, String name) {
        return TeacherGitCredentialGroupEntity.builder().id(UUID.randomUUID()).organizationId(ORGANIZATION)
                .ownerUserId(owner).name(name).createdAt(NOW).updatedAt(NOW).build();
    }
}
