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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PostDuplicateStateServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID CANONICAL_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(UUID.randomUUID(), Set.of("PROFESSOR"));
    private static final CommunityRole ROLE = CommunityRole.PROFESSOR;

    private PostJpaRepository posts;
    private CohortAccessGuard accessGuard;
    private CohortPermissionService permissionService;
    private PostDuplicateStateService service;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        permissionService = mock(CohortPermissionService.class);
        service = new PostDuplicateStateService(posts, accessGuard, permissionService);
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(ROLE);
    }

    private PostEntity post(final UUID id, final UUID cohortId, final String type, final String status) {
        PostEntity entity = PostTestFactory.createWithStatus(id, cohortId, AUTHOR_ID, type, null, status, false);
        when(posts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));
        when(posts.findById(id)).thenReturn(Optional.of(entity));
        return entity;
    }

    private ContentStateChange authorizeAndMark(final UUID postId, final UUID canonicalId) {
        return service.markDuplicate(postId, canonicalId, service.authorize(postId, MODERATOR));
    }

    private void assertFails(final String errorType) {
        assertThatThrownBy(() -> authorizeAndMark(POST_ID, CANONICAL_ID))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(errorType));
    }

    @Test
    @DisplayName("Marca la pregunta como DUPLICATE enlazada a la original y devuelve el cambio")
    void marksQuestionAsDuplicate() {
        PostEntity post = post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "CLOSED");

        ContentStateChange change = authorizeAndMark(POST_ID, CANONICAL_ID);

        assertThat(post.getStatus()).isEqualTo("DUPLICATE");
        assertThat(post.getCanonicalPostId()).isEqualTo(CANONICAL_ID);
        assertThat(change.targetType()).isEqualTo(ReportTargetType.POST);
        assertThat(change.targetId()).isEqualTo(POST_ID);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.authorUserId()).isEqualTo(AUTHOR_ID);
        assertThat(change.role()).isEqualTo(ROLE);
        assertThat(change.hidden()).isFalse();
        assertThat(change.before()).isEqualTo(Map.of("status", "OPEN"));
        assertThat(change.after()).isEqualTo(Map.of("status", "DUPLICATE",
                "canonical_post_id", CANONICAL_ID.toString()));
        verify(posts).save(post);
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MARK_DUPLICATES);
        verify(permissionService, times(2)).checkCommunityNotReadOnly(COHORT_ID);
    }

    @Test
    @DisplayName("Sin permiso MARK_DUPLICATES responde 403 y no modifica la pregunta")
    void withoutPermissionIsDenied() {
        PostEntity post = post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MARK_DUPLICATES);

        assertFails(ErrorTypes.ACCESS_DENIED);

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Una comunidad de solo lectura responde 409 community-read-only")
    void readOnlyCommunityIsRejected() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertFails(ErrorTypes.COMMUNITY_READ_ONLY);
    }

    @Test
    @DisplayName("Una pregunta inexistente o borrada responde 404")
    void unknownPostIsNotFound() {
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.empty());

        assertFails(ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Una original inexistente o borrada responde 404")
    void unknownCanonicalIsNotFound() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        when(posts.findById(CANONICAL_ID)).thenReturn(Optional.empty());

        assertFails(ErrorTypes.NOT_FOUND);

        PostEntity deleted = PostTestFactory.createWithStatus(
                CANONICAL_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", true);
        when(posts.findById(CANONICAL_ID)).thenReturn(Optional.of(deleted));

        assertFails(ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Una original de otra cohorte responde 422")
    void canonicalFromAnotherCohortIsInvalid() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, UUID.randomUUID(), "QUESTION", "OPEN");

        assertFails(ErrorTypes.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Una pregunta no puede ser duplicada de si misma")
    void selfDuplicateIsInvalid() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");

        assertThatThrownBy(() -> authorizeAndMark(POST_ID, POST_ID))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));
    }

    @Test
    @DisplayName("Una original que ya es DUPLICATE (cadena) o esta oculta responde 422")
    void duplicateOrHiddenCanonicalIsInvalid() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        PostEntity canonical = post(CANONICAL_ID, COHORT_ID, "QUESTION", "DUPLICATE");

        assertFails(ErrorTypes.VALIDATION_FAILED);

        canonical.setStatus("HIDDEN");

        assertFails(ErrorTypes.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Solo las preguntas pueden ser duplicadas o ser la original")
    void onlyQuestionsApply() {
        post(POST_ID, COHORT_ID, "CHALLENGE_RESOLUTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "OPEN");

        assertFails(ErrorTypes.VALIDATION_FAILED);

        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "CHALLENGE_RESOLUTION", "OPEN");

        assertFails(ErrorTypes.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Duplicar una pregunta HIDDEN o ya DUPLICATE responde 409")
    void hiddenOrAlreadyDuplicateTargetConflicts() {
        PostEntity post = post(POST_ID, COHORT_ID, "QUESTION", "HIDDEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "OPEN");

        assertFails(ErrorTypes.CONFLICT);

        post.setStatus("DUPLICATE");

        assertFails(ErrorTypes.CONFLICT);
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("authorize resuelve el rol sin bloquear la pregunta")
    void authorizeDoesNotLockTheQuestion() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");

        ModerationAuthorization authorization = service.authorize(POST_ID, MODERATOR);

        assertThat(authorization).isEqualTo(new ModerationAuthorization(COHORT_ID, ROLE));
        verify(posts, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("markDuplicate no vuelve a resolver el rol ni llama al guard de la cohorte")
    void markDuplicateDoesNotResolveTheRoleAgain() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "OPEN");

        service.markDuplicate(POST_ID, CANONICAL_ID, new ModerationAuthorization(COHORT_ID, ROLE));

        verifyNoInteractions(accessGuard);
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("markDuplicate rechaza una pregunta que cambio de cohorte tras autorizar")
    void markDuplicateRejectsQuestionOfAnotherCohort() {
        PostEntity post = post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "OPEN");

        assertThatThrownBy(() -> service.markDuplicate(POST_ID, CANONICAL_ID,
                new ModerationAuthorization(UUID.randomUUID(), ROLE)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("markDuplicate vuelve a validar el modo solo lectura bajo el bloqueo")
    void markDuplicateRechecksReadOnlyUnderTheLock() {
        post(POST_ID, COHORT_ID, "QUESTION", "OPEN");
        post(CANONICAL_ID, COHORT_ID, "QUESTION", "OPEN");
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.markDuplicate(POST_ID, CANONICAL_ID,
                new ModerationAuthorization(COHORT_ID, ROLE)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(posts, never()).save(any());
    }
}
