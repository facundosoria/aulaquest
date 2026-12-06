package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PostFeatureStateServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("PROFESSOR"));
    private static final CommunityRole MODERATOR_ROLE = CommunityRole.PROFESSOR;

    private PostJpaRepository posts;
    private CohortAccessGuard accessGuard;
    private CohortPermissionService permissionService;
    private PostFeatureStateService service;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        permissionService = mock(CohortPermissionService.class);

        service = new PostFeatureStateService(posts, accessGuard, permissionService);

        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(MODERATOR_ROLE);
    }

    private PostEntity createPost(final boolean isFeatured, final String status,
                                  final String postType, final boolean isDeleted) {
        final PostEntity post = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, AUTHOR_ID, postType, null, status, isDeleted);
        post.setFeatured(isFeatured);
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(post));
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
        return post;
    }

    @Test
    @DisplayName("Alternar de no destacada a destacada actualiza el post y devuelve el cambio")
    void toggleFeatureFromFalseToTrue() {
        final PostEntity post = createPost(false, "OPEN", "QUESTION", false);
        final Instant beforeUpdate = post.getUpdatedAt();

        final ContentStateChange change = authorizeAndToggle();

        assertThat(post.isFeatured()).isTrue();
        assertThat(post.getUpdatedAt()).isAfterOrEqualTo(beforeUpdate);
        verify(posts).save(post);
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.FEATURE_POSTS);
        verify(permissionService, times(2)).checkCommunityNotReadOnly(COHORT_ID);

        assertThat(change.targetType()).isEqualTo(ReportTargetType.POST);
        assertThat(change.targetId()).isEqualTo(POST_ID);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.authorUserId()).isEqualTo(AUTHOR_ID);
        assertThat(change.role()).isEqualTo(MODERATOR_ROLE);
        assertThat(change.hidden()).isFalse();
        assertThat(change.before()).isEqualTo(Map.of("is_featured", false));
        assertThat(change.after()).isEqualTo(Map.of("is_featured", true));
    }

    @Test
    @DisplayName("Alternar de destacada a no destacada actualiza el post y devuelve el cambio")
    void toggleFeatureFromTrueToFalse() {
        final PostEntity post = createPost(true, "OPEN", "QUESTION", false);

        final ContentStateChange change = authorizeAndToggle();

        assertThat(post.isFeatured()).isFalse();
        verify(posts).save(post);

        assertThat(change.before()).isEqualTo(Map.of("is_featured", true));
        assertThat(change.after()).isEqualTo(Map.of("is_featured", false));
    }

    @Test
    @DisplayName("Post inexistente responde 404 not-found")
    void toggleFeatureNotFoundThrows404() {
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Publicacion no encontrada");
                });

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Post borrado responde 404 not-found")
    void toggleFeatureDeletedPostThrows404() {
        createPost(false, "OPEN", "QUESTION", true);

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Publicacion no encontrada");
                });

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Post oculto responde 409 conflict")
    void toggleFeatureHiddenPostThrows409() {
        createPost(false, "HIDDEN", "QUESTION", false);

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo("No se puede destacar una publicacion oculta");
                });

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Post de tipo distinto a QUESTION responde 422 validation-failed")
    void toggleFeatureNonQuestionPostThrows422() {
        createPost(false, "OPEN", "CHALLENGE_RESOLUTION", false);

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED);
                    assertThat(e.getMessage()).isEqualTo("FEATURE solo aplica a preguntas");
                });

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Sin permiso FEATURE_POSTS responde 403 access-denied")
    void toggleFeatureWithoutPermissionThrows403() {
        createPost(false, "OPEN", "QUESTION", false);
        doThrow(CommunityException.accessDenied("Access denied"))
                .when(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.FEATURE_POSTS);

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED);
                });

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Comunidad de solo lectura responde 409 community-read-only")
    void toggleFeatureReadOnlyCommunityThrows409() {
        createPost(false, "OPEN", "QUESTION", false);
        doThrow(CommunityException.communityReadOnly("Community is read-only"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(this::authorizeAndToggle)
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY);
                });

        verify(posts, never()).save(any());
    }

    private ContentStateChange authorizeAndToggle() {
        return service.toggleFeature(POST_ID, service.authorize(POST_ID, MODERATOR));
    }

    @Test
    @DisplayName("authorize resuelve el rol sin bloquear el post")
    void authorizeDoesNotLockThePost() {
        createPost(false, "OPEN", "QUESTION", false);

        final ModerationAuthorization authorization = service.authorize(POST_ID, MODERATOR);

        assertThat(authorization).isEqualTo(new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE));
        verify(posts, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("toggleFeature no vuelve a resolver el rol ni llama al guard de la cohorte")
    void toggleFeatureDoesNotResolveTheRoleAgain() {
        createPost(false, "OPEN", "QUESTION", false);

        service.toggleFeature(POST_ID, new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE));

        verifyNoInteractions(accessGuard);
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("toggleFeature rechaza un post que cambio de cohorte tras autorizar")
    void toggleFeatureRejectsPostOfAnotherCohort() {
        final PostEntity post = createPost(false, "OPEN", "QUESTION", false);

        assertThatThrownBy(() -> service.toggleFeature(POST_ID,
                new ModerationAuthorization(UUID.randomUUID(), MODERATOR_ROLE)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.isFeatured()).isFalse();
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("toggleFeature vuelve a validar el modo solo lectura bajo el bloqueo")
    void toggleFeatureRechecksReadOnlyUnderTheLock() {
        createPost(false, "OPEN", "QUESTION", false);
        doThrow(CommunityException.communityReadOnly("Community is read-only"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.toggleFeature(POST_ID,
                new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(posts, never()).save(any());
    }
}
