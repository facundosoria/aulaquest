package ar.edu.utn.frc.tup.p4.community.forums.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.UpdateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ForumArchivedPolicyTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal TEACHER = GatewayPrincipal.person(USER_ID, Set.of("TEACHER"));

    private ForumRepository repository;
    private CohortPermissionService permissions;
    private CohortCommunityService communities;
    private PlatformTransactionManager transactionManager;
    private ForumService service;

    @BeforeEach
    void setUp() {
        repository = mock(ForumRepository.class);
        permissions = mock(CohortPermissionService.class);
        communities = mock(CohortCommunityService.class);
        transactionManager = mock(PlatformTransactionManager.class);

        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());

        service = new ForumService(repository, permissions, communities, transactionManager);
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
    }

    private ForumResponse sampleForum(final String title, final int order, final boolean archived) {
        return new ForumResponse(FORUM_ID, COHORT_ID, title, "Description", order, true, archived, USER_ID, Instant.now());
    }

    @Test
    @DisplayName("updateForum with isArchived=true marks forum as archived")
    void updateForum_archiveForum_setsArchivedTrue() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(sampleForum("General", 0, false)));
        when(repository.update(eq(FORUM_ID), any(ForumFields.class)))
                .thenReturn(sampleForum("General", 0, true));

        final UpdateForumRequest request = new UpdateForumRequest(null, null, null, true);
        final ForumResponse result = service.update(FORUM_ID, request, TEACHER);

        assertThat(result.isArchived()).isTrue();
        final ArgumentCaptor<ForumFields> captor = ArgumentCaptor.forClass(ForumFields.class);
        verify(repository).update(eq(FORUM_ID), captor.capture());
        assertThat(captor.getValue().archived()).isTrue();
    }

    @Test
    @DisplayName("updateForum with isArchived=false unarchives the forum")
    void updateForum_unarchiveForum_allowsFutureWrites() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(sampleForum("General", 0, true)));
        when(repository.update(eq(FORUM_ID), any(ForumFields.class)))
                .thenReturn(sampleForum("General", 0, false));

        final UpdateForumRequest request = new UpdateForumRequest(null, null, null, false);
        final ForumResponse result = service.update(FORUM_ID, request, TEACHER);

        assertThat(result.isArchived()).isFalse();
        final ArgumentCaptor<ForumFields> captor = ArgumentCaptor.forClass(ForumFields.class);
        verify(repository).update(eq(FORUM_ID), captor.capture());
        assertThat(captor.getValue().archived()).isFalse();
    }

    @Test
    @DisplayName("deleteForum throws conflict when forum has posts and cannot be hard deleted")
    void deleteForum_withPosts_throwsConflict() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(sampleForum("General", 0, false)));
        when(repository.hasLivePosts(FORUM_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("deleteForum deletes forum when it has no posts")
    void deleteForum_withoutPosts_deletesForum() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(sampleForum("General", 0, false)));
        when(repository.hasLivePosts(FORUM_ID)).thenReturn(false);

        service.delete(FORUM_ID, TEACHER);

        verify(repository).markDeleted(FORUM_ID);
    }

    @Test
    @DisplayName("listForums includes both archived and active forums")
    void listForums_includesArchivedForumsInResponse() {
        final List<ForumResponse> list = List.of(
                sampleForum("Activo", 0, false),
                sampleForum("Archivado", 1, true)
        );
        when(repository.findByCohort(COHORT_ID)).thenReturn(list);

        final List<ForumResponse> result = service.list(COHORT_ID, TEACHER);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).isArchived()).isFalse();
        assertThat(result.get(1).isArchived()).isTrue();
    }

    @Test
    @DisplayName("updateForum throws CommunityException when community is read-only")
    void updateForum_whenCommunityReadOnly_throwsCommunityReadOnly() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(true));

        final UpdateForumRequest request = new UpdateForumRequest("Nuevo título", null, null, null);

        assertThatThrownBy(() -> service.update(FORUM_ID, request, TEACHER))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(409));
    }
}
