package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Transactional;

/** Checks that run in {@link CommentService}, before the write transaction of {@link CommentWriter}. */
class CommentServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID CALLER_ID = UUID.randomUUID();
    private static final GatewayPrincipal CALLER = GatewayPrincipal.person(CALLER_ID, Set.of("STUDENT"));
    private static final CreateCommentRequest REQUEST = new CreateCommentRequest("Un comentario");

    private PostJpaRepository posts;
    private PostAnswerJpaRepository answers;
    private PostVisibilityService visibility;
    private CohortPermissionService permissions;
    private CohortAccessGuard accessGuard;
    private CommentWriter writer;
    private CommentService service;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        answers = mock(PostAnswerJpaRepository.class);
        visibility = mock(PostVisibilityService.class);
        permissions = mock(CohortPermissionService.class);
        accessGuard = mock(CohortAccessGuard.class);
        writer = mock(CommentWriter.class);
        service = new CommentService(posts, answers, mock(PostCommentJpaRepository.class), visibility, permissions,
                accessGuard, writer);

        post = PostTestFactory.createWithStatus(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", false);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(visibility.canViewPostThread(eq(post), any())).thenReturn(true);
    }

    private PostAnswerEntity givenAnswer(final boolean hidden) {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setHidden(hidden);
        when(answers.findById(ANSWER_ID)).thenReturn(Optional.of(answer));
        return answer;
    }

    private static void assertRejectedWith(final Runnable call, final String type) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(CommunityException.class, e -> assertThat(e.getType()).isEqualTo(type));
    }

    @Test
    @DisplayName("Resuelve rol, visibilidad, solo lectura y permiso antes de entregar la escritura (issue 111)")
    void commentPostChecksEverythingBeforeTheWriter() {
        final PostCommentResponse stored = mock(PostCommentResponse.class);
        when(writer.commentPost(eq(POST_ID), eq(COHORT_ID), any(), eq(CommunityRole.STUDENT), eq("Un comentario"), eq("MARKDOWN")))
                .thenReturn(stored);

        assertThat(service.commentPost(POST_ID, REQUEST, CALLER)).isSameAs(stored);

        InOrder order = inOrder(permissions, visibility, accessGuard, writer);
        order.verify(permissions).resolveRole(eq(COHORT_ID), any());
        order.verify(visibility).canViewPostThread(eq(post), any());
        order.verify(permissions).checkCommunityNotReadOnly(COHORT_ID);
        order.verify(accessGuard).requireResolved(CALLER, CommunityRole.STUDENT, CohortPermission.REPLY);
        order.verify(writer).commentPost(eq(POST_ID), eq(COHORT_ID), any(), eq(CommunityRole.STUDENT),
                eq("Un comentario"), eq("MARKDOWN"));
        verify(permissions, org.mockito.Mockito.times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("El servicio no abre transacciones: la escritura es del CommentWriter")
    void commentMethodsAreNotTransactional() throws NoSuchMethodException {
        assertThat(CommentService.class.getMethod("commentPost", UUID.class, CreateCommentRequest.class,
                GatewayPrincipal.class).isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(CommentService.class.getMethod("commentAnswer", UUID.class, CreateCommentRequest.class,
                GatewayPrincipal.class).isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(CommentWriter.class.getMethod("commentPost", UUID.class, UUID.class, UserIdentity.class,
                CommunityRole.class, String.class, String.class).isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(CommentWriter.class.getMethod("commentAnswer", UUID.class, UUID.class, UserIdentity.class,
                CommunityRole.class, String.class, String.class).isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    @DisplayName("Entrega a la escritura la identidad con el rol efectivo de cohorte")
    void commentPostHandsTheEffectiveUserToTheWriter() {
        service.commentPost(POST_ID, REQUEST, CALLER);

        verify(writer).commentPost(eq(POST_ID), eq(COHORT_ID),
                eq(UserIdentity.from(CALLER).withRole("STUDENT")), eq(CommunityRole.STUDENT),
                eq("Un comentario"), eq("MARKDOWN"));
    }

    @Test
    @DisplayName("Un administrador de plataforma conserva su identidad sin rol de cohorte agregado")
    void commentPostKeepsTheIdentityOfAPlatformAdmin() {
        final GatewayPrincipal admin = GatewayPrincipal.person(CALLER_ID, Set.of("ADMIN"));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.ADMIN);

        service.commentPost(POST_ID, REQUEST, admin);

        verify(writer).commentPost(eq(POST_ID), eq(COHORT_ID), eq(UserIdentity.from(admin)),
                eq(CommunityRole.ADMIN), eq("Un comentario"), eq("MARKDOWN"));
    }

    @Test
    @DisplayName("Una publicacion inexistente responde 404 sin llamar a nadie")
    void commentPostOnAMissingPostIsNotFound() {
        when(posts.findById(POST_ID)).thenReturn(Optional.empty());

        assertRejectedWith(() -> service.commentPost(POST_ID, REQUEST, CALLER), ErrorTypes.NOT_FOUND);

        verifyNoInteractions(permissions, visibility, writer);
    }

    @Test
    @DisplayName("Una publicacion borrada o no visible responde 404 antes de mirar la comunidad")
    void commentPostOnAnInvisiblePostIsNotFound() {
        when(visibility.canViewPostThread(eq(post), any())).thenReturn(false);

        assertRejectedWith(() -> service.commentPost(POST_ID, REQUEST, CALLER), ErrorTypes.NOT_FOUND);

        verify(permissions, never()).checkCommunityNotReadOnly(any());
        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("La comunidad de solo lectura responde 409 antes de revisar el permiso")
    void commentPostOnAReadOnlyCommunityIsRejectedBeforeThePermission() {
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissions).checkCommunityNotReadOnly(COHORT_ID);

        assertRejectedWith(() -> service.commentPost(POST_ID, REQUEST, CALLER), ErrorTypes.COMMUNITY_READ_ONLY);

        verify(accessGuard, never()).requireResolved(any(), any(), any());
        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("Sin permiso para responder responde 403")
    void commentPostWithoutPermissionIsRejected() {
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(accessGuard).requireResolved(any(), any(), any());

        assertRejectedWith(() -> service.commentPost(POST_ID, REQUEST, CALLER), ErrorTypes.ACCESS_DENIED);

        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("Un hilo bloqueado responde 409 sin abrir la escritura")
    void commentPostOnALockedThreadIsRejected() {
        post.setStatus("LOCKED");

        assertRejectedWith(() -> service.commentPost(POST_ID, REQUEST, CALLER), ErrorTypes.CONFLICT);

        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("Comentar una respuesta oculta responde 404 antes de evaluar la visibilidad del hilo")
    void commentAnswerOnAHiddenAnswerIsNotFoundBeforeTheThreadVisibility() {
        givenAnswer(true);
        when(visibility.canViewHiddenContent(any(), eq(AUTHOR_ID))).thenReturn(false);

        assertRejectedWith(() -> service.commentAnswer(ANSWER_ID, REQUEST, CALLER), ErrorTypes.NOT_FOUND);

        verify(visibility, never()).canViewPostThread(any(), any());
        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("Comentar una respuesta resuelve el acceso antes de entregar la escritura")
    void commentAnswerChecksEverythingBeforeTheWriter() {
        givenAnswer(false);

        service.commentAnswer(ANSWER_ID, REQUEST, CALLER);

        InOrder order = inOrder(permissions, visibility, accessGuard, writer);
        order.verify(permissions).resolveRole(eq(COHORT_ID), any());
        order.verify(visibility).canViewPostThread(eq(post), any());
        order.verify(permissions).checkCommunityNotReadOnly(COHORT_ID);
        order.verify(accessGuard).requireResolved(CALLER, CommunityRole.STUDENT, CohortPermission.REPLY);
        order.verify(writer).commentAnswer(eq(ANSWER_ID), eq(COHORT_ID), any(), eq(CommunityRole.STUDENT),
                eq("Un comentario"), eq("MARKDOWN"));
    }

    @Test
    @DisplayName("Una respuesta inexistente o borrada responde 404")
    void commentAnswerOnAMissingAnswerIsNotFound() {
        assertRejectedWith(() -> service.commentAnswer(ANSWER_ID, REQUEST, CALLER), ErrorTypes.NOT_FOUND);

        final PostAnswerEntity deleted = givenAnswer(false);
        deleted.setDeleted(true);

        assertRejectedWith(() -> service.commentAnswer(ANSWER_ID, REQUEST, CALLER), ErrorTypes.NOT_FOUND);
        verifyNoInteractions(writer);
    }

}
