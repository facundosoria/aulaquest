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
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PostStatusStateServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(UUID.randomUUID(), Set.of("PROFESSOR"));

    private PostJpaRepository posts;
    private CohortAccessGuard accessGuard;
    private CohortPermissionService permissionService;
    private ModerationAuditService auditService;
    private PostStatusStateService service;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        permissionService = mock(CohortPermissionService.class);
        auditService = mock(ModerationAuditService.class);
        service = new PostStatusStateService(posts, accessGuard, permissionService, auditService);
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
    }

    private PostEntity givenPost(final String status) {
        final PostEntity post = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, status, false);
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(post));
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
        return post;
    }

    @ParameterizedTest
    @CsvSource({"CLOSE, OPEN, CLOSED, CLOSE_QUESTIONS", "REOPEN, CLOSED, OPEN, CLOSE_QUESTIONS",
            "LOCK, OPEN, LOCKED, LOCK_POSTS", "LOCK, CLOSED, LOCKED, LOCK_POSTS"})
    @DisplayName("Cada transicion valida cambia el estado, exige su permiso y devuelve antes y despues")
    void validTransitionsChangeTheStatusUnderTheRightPermission(final ModerationAction action,
            final String from, final String to, final CohortPermission permission) {
        final PostEntity post = givenPost(from);

        final ContentStateChange change = authorizeAndApply(action);

        assertThat(post.getStatus()).isEqualTo(to);
        verify(posts).save(post);
        verify(accessGuard).require(COHORT_ID, MODERATOR, permission);
        verify(permissionService, times(2)).checkCommunityNotReadOnly(COHORT_ID);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.authorUserId()).isEqualTo(AUTHOR_ID);
        assertThat(change.hidden()).isFalse();
        assertThat(change.before()).isEqualTo(Map.of("status", from));
        assertThat(change.after()).isEqualTo(Map.of("status", to));
    }

    @Test
    @DisplayName("UNLOCK devuelve el post al estado que tenia antes del bloqueo, segun la auditoria")
    void unlockReturnsToTheStatusRecordedBeforeTheLock() {
        final PostEntity post = givenPost("LOCKED");
        when(auditService.previousStatusBefore("POST", POST_ID, "LOCK_POST", "OPEN")).thenReturn("CLOSED");

        authorizeAndApply(ModerationAction.UNLOCK);

        assertThat(post.getStatus()).isEqualTo("CLOSED");
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.LOCK_POSTS);
    }

    @ParameterizedTest
    @CsvSource({"CLOSE, CLOSED", "CLOSE, LOCKED", "CLOSE, HIDDEN", "CLOSE, DUPLICATE", "REOPEN, OPEN",
            "REOPEN, LOCKED", "LOCK, LOCKED", "LOCK, HIDDEN", "LOCK, DUPLICATE", "UNLOCK, OPEN",
            "UNLOCK, CLOSED"})
    @DisplayName("Una transicion que el estado actual no admite responde 409 y no guarda nada")
    void invalidTransitionsAreConflicts(final ModerationAction action, final String status) {
        final PostEntity post = givenPost(status);

        assertThatThrownBy(() -> authorizeAndApply(action))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.getStatus()).isEqualTo(status);
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Post inexistente o borrado responde 404")
    void missingPostIsNotFound() {
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authorizeAndApply(ModerationAction.CLOSE))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Sin el permiso de la matriz D8 no se cambia el estado")
    void deniedPermissionLeavesThePostUntouched() {
        final PostEntity post = givenPost("OPEN");
        doThrow(CommunityException.accessDenied("no"))
                .when(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.LOCK_POSTS);

        assertThatThrownBy(() -> authorizeAndApply(ModerationAction.LOCK))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED));

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("En una comunidad de solo lectura no se cambia el estado")
    void readOnlyCommunityRejectsTheChange() {
        final PostEntity post = givenPost("OPEN");
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> authorizeAndApply(ModerationAction.CLOSE))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        assertThat(post.getStatus()).isEqualTo("OPEN");
    }

    private ContentStateChange authorizeAndApply(final ModerationAction action) {
        return service.apply(POST_ID, action, service.authorize(POST_ID, action, MODERATOR));
    }

    @Test
    @DisplayName("authorize resuelve el rol sin bloquear el post")
    void authorizeDoesNotLockThePost() {
        givenPost("OPEN");

        final ModerationAuthorization authorization = service.authorize(POST_ID, ModerationAction.CLOSE, MODERATOR);

        assertThat(authorization).isEqualTo(new ModerationAuthorization(COHORT_ID, CommunityRole.PROFESSOR));
        verify(posts, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("apply no vuelve a resolver el rol ni llama al guard de la cohorte")
    void applyDoesNotResolveTheRoleAgain() {
        givenPost("OPEN");

        service.apply(POST_ID, ModerationAction.CLOSE,
                new ModerationAuthorization(COHORT_ID, CommunityRole.PROFESSOR));

        verifyNoInteractions(accessGuard);
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("apply rechaza un post que cambio de cohorte tras autorizar")
    void applyRejectsPostOfAnotherCohort() {
        final PostEntity post = givenPost("OPEN");

        assertThatThrownBy(() -> service.apply(POST_ID, ModerationAction.CLOSE,
                new ModerationAuthorization(UUID.randomUUID(), CommunityRole.PROFESSOR)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("apply vuelve a validar el modo solo lectura bajo el bloqueo")
    void applyRechecksReadOnlyUnderTheLock() {
        final PostEntity post = givenPost("OPEN");
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.apply(POST_ID, ModerationAction.CLOSE,
                new ModerationAuthorization(COHORT_ID, CommunityRole.PROFESSOR)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        assertThat(post.getStatus()).isEqualTo("OPEN");
    }
}
