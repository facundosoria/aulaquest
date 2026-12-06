package ar.edu.utn.frc.tup.p4.community.forums.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.community.forums.domain.PostTagContext;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.TagRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class TagServiceTest {

    @Mock
    private TagRepository repository;

    @Mock
    private CohortMembershipPort membership;

    @Mock
    private CohortModeratorAssignmentJpaRepository moderators;

    @Mock
    private CohortCommunityJpaRepository communities;

    @Mock
    private CohortCommunityService cohortCommunities;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private PermissionEvaluator permissionEvaluator;

    private TagService service;

    private final UUID postId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lenient().doAnswer(invocation -> {
            final AuthzIdentity identity = invocation.getArgument(0);
            if (identity.roles().contains("ADMIN") || identity.roles().contains("GESTOR")) {
                return null;
            }
            throw new PermissionDeniedException();
        }).when(permissionEvaluator).require(any(AuthzIdentity.class),
                eq("community.cohort-oversight.read"), any(String[].class));
        service = new TagService(repository, new CohortPermissionService(membership, moderators, communities,
                new OrganizationPolicy(), permissionEvaluator),
                cohortCommunities, transactionManager);
    }

    @Test
    @DisplayName("updatePostTags should throw validation error when tags list is invalid")
    void updatePostTags_invalidSize_throwsValidation() {
        assertThatThrownBy(() -> service.updatePostTags(postId, null))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("tags must contain at most 5 names");

        assertThatThrownBy(() -> service.updatePostTags(postId, List.of("t1", "t2", "t3", "t4", "t5", "t6")))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("tags must contain at most 5 names");
    }

    @Test
    @DisplayName("updatePostTags with empty list should disassociate all current tags and associate none")
    void updatePostTags_emptyList_disassociatesAllTags() {
        PostTagContext post = new PostTagContext(cohortId, authorId, false);
        when(repository.lockPost(postId)).thenReturn(Optional.of(post));

        UUID javaTagId = UUID.randomUUID();
        UUID springTagId = UUID.randomUUID();

        when(repository.findAssignedTags(postId)).thenReturn(Map.of(
                "java", javaTagId,
                "spring", springTagId
        ));

        service.updatePostTags(postId, List.of());

        verify(repository).disassociate(postId, javaTagId);
        verify(repository).disassociate(postId, springTagId);
        verify(repository, never()).acquire(any(), any(), any());
        verify(repository, never()).associate(any(), any());
    }

    @Test
    @DisplayName("updatePostTags should throw not found when post does not exist")
    void updatePostTags_postNotFound_throwsNotFound() {
        when(repository.lockPost(postId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updatePostTags(postId, List.of("java")))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Post not found");
    }

    @Test
    @DisplayName("updatePostTags should throw community read only when community is read only")
    void updatePostTags_readOnly_throwsCommunityReadOnly() {
        PostTagContext post = new PostTagContext(cohortId, authorId, true);
        when(repository.lockPost(postId)).thenReturn(Optional.of(post));

        assertThatThrownBy(() -> service.updatePostTags(postId, List.of("java")))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Cannot assign tags in a read-only community");
    }

    @Test
    @DisplayName("updatePostTags should disassociate removed tags and associate newly added tags")
    void updatePostTags_success() {
        PostTagContext post = new PostTagContext(cohortId, authorId, false);
        when(repository.lockPost(postId)).thenReturn(Optional.of(post));

        UUID javaTagId = UUID.randomUUID();
        UUID springTagId = UUID.randomUUID();
        UUID dockerTagId = UUID.randomUUID();

        // Current tags: "java", "spring"
        when(repository.findAssignedTags(postId)).thenReturn(Map.of(
                "java", javaTagId,
                "spring", springTagId
        ));

        // New tags: "spring", "docker"
        when(repository.acquire(cohortId, "docker", authorId)).thenReturn(dockerTagId);

        service.updatePostTags(postId, List.of("spring", "docker"));

        // java was removed
        verify(repository).disassociate(postId, javaTagId);
        // spring was kept (not disassociated, not re-associated)
        verify(repository, never()).disassociate(postId, springTagId);
        // docker was added
        verify(repository).acquire(cohortId, "docker", authorId);
        verify(repository).associate(postId, dockerTagId);
    }

    @Test
    @DisplayName("assignToPost should acquire and associate each tag")
    void assignToPost_success() {
        PostTagContext post = new PostTagContext(cohortId, authorId, false);
        when(repository.lockPost(postId)).thenReturn(Optional.of(post));

        UUID tagId = UUID.randomUUID();
        when(repository.acquire(cohortId, "java", authorId)).thenReturn(tagId);

        service.assignToPost(postId, List.of("java"));

        verify(repository).acquire(cohortId, "java", authorId);
        verify(repository).associate(postId, tagId);
    }

    @Test
    @DisplayName("assignToPost with empty or null list should be a no-op")
    void assignToPost_emptyOrNull_doesNothing() {
        service.assignToPost(postId, List.of());
        service.assignToPost(postId, null);

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("assignToPost with more than 5 tags should throw validation error")
    void assignToPost_exceedsMaxTags_throwsValidation() {
        assertThatThrownBy(() -> service.assignToPost(postId, List.of("t1", "t2", "t3", "t4", "t5", "t6")))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("tags must contain at most 5 names");
    }

    @Test
    @DisplayName("suggest should succeed for admin without membership check")
    void suggest_admin_bypassesMembership() {
        UUID adminId = UUID.randomUUID();
        GatewayPrincipal admin = GatewayPrincipal.person(adminId, TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        when(repository.suggest(cohortId, "jav")).thenReturn(List.of(
                new TagResponse(UUID.randomUUID(), "java", "java", 5)
        ));

        List<TagResponse> results = service.suggest(cohortId, "jav", admin);

        assertThat(results).hasSize(1);
        verifyNoInteractions(membership, moderators);
    }

    @Test
    @DisplayName("suggest provisions the community of a first visit after the access check and then reads")
    void suggest_authorizedCaller_provisionsCommunityBeforeReading() {
        GatewayPrincipal admin = GatewayPrincipal.person(
                UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        when(repository.suggest(cohortId, "")).thenReturn(List.of());

        List<TagResponse> results = service.suggest(cohortId, null, admin);

        assertThat(results).isEmpty();
        InOrder order = inOrder(cohortCommunities, repository);
        order.verify(cohortCommunities).ensureProvisioned(cohortId);
        order.verify(repository).suggest(cohortId, "");
    }

    @Test
    @DisplayName("suggest rejects a non-member and never provisions the community")
    void suggest_nonMember_isRejectedWithoutProvisioning() {
        UUID userId = UUID.randomUUID();
        GatewayPrincipal student = GatewayPrincipal.person(
                userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(membership.findRole(cohortId, userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suggest(cohortId, "jav", student))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(cohortCommunities);
        verify(repository, never()).suggest(any(), any());
    }
}
