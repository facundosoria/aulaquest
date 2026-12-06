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
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

class CommentEditServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal AUTHOR = GatewayPrincipal.person(AUTHOR_ID, Set.of("STUDENT"));

    private PostCommentJpaRepository comments;
    private PostJpaRepository posts;
    private CohortPermissionService permissionService;
    private CohortAccessGuard accessGuard;
    private ContentRevisionService revisionService;
    private AgentNoteRequestService agentNoteRequestService;
    private EditWindow editWindow;
    private PlatformTransactionManager transactionManager;
    private CommentEditService service;
    private PostCommentEntity comment;

    @BeforeEach
    void setUp() {
        comments = mock(PostCommentJpaRepository.class);
        posts = mock(PostJpaRepository.class);
        permissionService = mock(CohortPermissionService.class);
        accessGuard = mock(CohortAccessGuard.class);
        revisionService = mock(ContentRevisionService.class);
        agentNoteRequestService = mock(AgentNoteRequestService.class);
        editWindow = mock(EditWindow.class);
        transactionManager = mock(PlatformTransactionManager.class);
        service = new CommentEditService(comments, posts, permissionService, accessGuard, revisionService,
                mock(PostAnswerJpaRepository.class),
                new PostVisibilityService(mock(ChallengeReleaseService.class), mock(CohortCommunityJpaRepository.class)),
                agentNoteRequestService, editWindow,
                transactionManager);
        when(permissionService.resolveRole(any(), any())).thenReturn(CommunityRole.STUDENT);

        comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setCohortId(COHORT_ID);
        comment.setPostId(POST_ID);
        comment.setAuthorUserId(AUTHOR_ID);
        comment.setContentText("Texto original");
        when(comments.findById(COMMENT_ID)).thenReturn(Optional.of(comment));
        givenPostWithStatus("OPEN");
    }

    private void givenPostWithStatus(final String status) {
        final PostEntity post = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, status, false);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
    }

    private void assertRejectedWith(final GatewayPrincipal caller, final String type) {
        assertThatThrownBy(() -> service.edit(COMMENT_ID, new UpdateCommentRequest("Texto nuevo"), caller))
                .isInstanceOfSatisfying(CommunityException.class, e -> assertThat(e.getType()).isEqualTo(type));
        assertThat(comment.getContentText()).isEqualTo("Texto original");
        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("El autor reemplaza el texto")
    void authorEditsTheComment() {
        final PostCommentResponse response = service.edit(COMMENT_ID, new UpdateCommentRequest("Texto nuevo"), AUTHOR);

        assertThat(response.contentText()).isEqualTo("Texto nuevo");
        assertThat(comment.getContentText()).isEqualTo("Texto nuevo");
        verify(comments).save(comment);
        verify(accessGuard).requireResolved(AUTHOR, CommunityRole.STUDENT, CohortPermission.REPLY);
        verify(revisionService).record(COHORT_ID, ReportTargetType.COMMENT, COMMENT_ID, AUTHOR_ID,
                new ContentVersion(null, "Texto original"));
    }

    @Test
    @DisplayName("Reenviar el mismo texto no guarda nada")
    void sameTextChangesNothing() {
        service.edit(COMMENT_ID, new UpdateCommentRequest("Texto original"), AUTHOR);

        verify(comments, never()).save(any());
        verify(revisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Vencido el plazo de edicion el autor recibe 409 y no se guarda nada")
    void expiredEditWindowRejectsTheEdit() {
        doThrow(CommunityException.editWindowExpired("vencio", 15)).when(editWindow).requireOpen(any());

        assertRejectedWith(AUTHOR, ErrorTypes.EDIT_WINDOW_EXPIRED);
        verify(revisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Quien no es el autor recibe 403, aunque sea docente")
    void onlyTheAuthorMayEdit() {
        assertRejectedWith(GatewayPrincipal.person(UUID.randomUUID(), Set.of("PROFESSOR")), ErrorTypes.ACCESS_DENIED);
    }

    @Test
    @DisplayName("Un comentario oculto por moderacion no se edita (409)")
    void hiddenCommentCannotBeEdited() {
        comment.setHidden(true);

        assertRejectedWith(AUTHOR, ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("En un hilo bloqueado no se edita (409)")
    void lockedThreadRejectsTheEdit() {
        givenPostWithStatus("LOCKED");

        assertRejectedWith(AUTHOR, ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("En una comunidad de solo lectura no se edita")
    void readOnlyCommunityRejectsTheEdit() {
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertRejectedWith(AUTHOR, ErrorTypes.COMMUNITY_READ_ONLY);
    }

    @Test
    @DisplayName("Un comentario borrado o inexistente responde 404")
    void missingOrDeletedCommentIsNotFound() {
        comment.setDeleted(true);

        assertRejectedWith(AUTHOR, ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("El rol se resuelve antes de abrir la transaccion y no se pide dentro (issue 111)")
    void resolvesTheRoleBeforeTheTransaction() {
        service.edit(COMMENT_ID, new UpdateCommentRequest("Texto nuevo"), AUTHOR);

        InOrder order = inOrder(permissionService, accessGuard, transactionManager, comments);
        order.verify(permissionService).resolveRole(eq(COHORT_ID), any());
        order.verify(accessGuard).requireResolved(AUTHOR, CommunityRole.STUDENT, CohortPermission.REPLY);
        order.verify(transactionManager).getTransaction(any());
        order.verify(comments).save(comment);
        verify(permissionService, org.mockito.Mockito.times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("Pasa el rol resuelto al pedido de nota del agente en vez de resolverlo dentro")
    void passesTheResolvedRoleToTheAgentNote() {
        when(permissionService.resolveRole(any(), any())).thenReturn(CommunityRole.STUDENT_MODERATOR);

        service.edit(COMMENT_ID, new UpdateCommentRequest("@agente ayuda"), AUTHOR);

        verify(agentNoteRequestService).onEditedMessage(any(), eq("Texto original"), eq("MARKDOWN"), any(),
                eq(CommunityRole.STUDENT_MODERATOR));
    }

    @Test
    @DisplayName("No abre la transaccion cuando el rol no permite comentar")
    void opensNoTransactionWhenTheRoleIsRejected() {
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(accessGuard).requireResolved(any(), any(), any());

        assertRejectedWith(AUTHOR, ErrorTypes.ACCESS_DENIED);

        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: el comentario se oculto despues de autorizar")
    void rejectsACommentHiddenAfterTheChecks() {
        final PostCommentEntity hidden = new PostCommentEntity();
        hidden.setId(COMMENT_ID);
        hidden.setCohortId(COHORT_ID);
        hidden.setPostId(POST_ID);
        hidden.setAuthorUserId(AUTHOR_ID);
        hidden.setContentText("Texto original");
        hidden.setHidden(true);
        when(comments.findById(COMMENT_ID)).thenReturn(Optional.of(comment), Optional.of(hidden));

        assertRejectedWith(AUTHOR, ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: el hilo se bloqueo despues de autorizar")
    void rejectsAThreadLockedAfterTheChecks() {
        final PostEntity open = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, "OPEN", false);
        final PostEntity locked = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, "LOCKED", false);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(open), Optional.of(locked));

        assertRejectedWith(AUTHOR, ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        org.mockito.Mockito.doNothing()
                .doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertRejectedWith(AUTHOR, ErrorTypes.COMMUNITY_READ_ONLY);
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: el comentario se borro despues de autorizar")
    void rejectsACommentDeletedAfterTheChecks() {
        final PostCommentEntity deleted = new PostCommentEntity();
        deleted.setDeleted(true);
        when(comments.findById(COMMENT_ID)).thenReturn(Optional.of(comment), Optional.of(deleted));

        assertRejectedWith(AUTHOR, ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Fuera de plazo se rechaza con el 409 de plazo vencido antes de abrir la transaccion (issue 101)")
    void editOutsideTheWindowIsRejectedBeforeTheTransaction() {
        org.mockito.Mockito.doThrow(CommunityException.editWindowExpired("vencido", 15))
                .when(editWindow).requireOpen(comment.getCreatedAt());

        assertRejectedWith(AUTHOR, ErrorTypes.EDIT_WINDOW_EXPIRED);

        verify(transactionManager, never()).getTransaction(any());
        verify(revisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Revalida el plazo dentro de la transaccion y no deja revision si vence")
    void rejectsAWindowThatExpiresInsideTheTransaction() {
        org.mockito.Mockito.doNothing()
                .doThrow(CommunityException.editWindowExpired("vencido", 15))
                .when(editWindow).requireOpen(comment.getCreatedAt());

        assertRejectedWith(AUTHOR, ErrorTypes.EDIT_WINDOW_EXPIRED);

        verify(revisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Un foro archivado rechaza la edicion del comentario con 409")
    void rejectsAnArchivedForum() {
        when(posts.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));

        assertRejectedWith(AUTHOR, ErrorTypes.FORUM_ARCHIVED);
    }

    @Test
    @DisplayName("El autor borra su comentario")
    void authorDeletesTheComment() {
        service.delete(COMMENT_ID, AUTHOR);

        assertThat(comment.isDeleted()).isTrue();
        verify(comments).save(comment);
    }

    @Test
    @DisplayName("Borrar un comentario en un foro archivado responde 409 y no lo borra")
    void deleteInAnArchivedForumIsRejected() {
        when(posts.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.delete(COMMENT_ID, AUTHOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.FORUM_ARCHIVED));
        assertThat(comment.isDeleted()).isFalse();
        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("Solo el autor borra su comentario")
    void anotherUserCannotDeleteTheComment() {
        final GatewayPrincipal other = GatewayPrincipal.person(UUID.randomUUID(), Set.of("STUDENT"));

        assertThatThrownBy(() -> service.delete(COMMENT_ID, other))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED));
        assertThat(comment.isDeleted()).isFalse();
    }

    @Test
    @DisplayName("Editar un comentario viejo (TEXT) lo pasa a MARKDOWN y la revision guarda TEXT")
    void editingALegacyTextCommentMovesItToMarkdown() {
        comment.setContentFormat("TEXT");

        final PostCommentResponse response = service.edit(COMMENT_ID, new UpdateCommentRequest("Texto *nuevo*"), AUTHOR);

        assertThat(response.contentFormat()).isEqualTo("MARKDOWN");
        assertThat(comment.getContentFormat()).isEqualTo("MARKDOWN");
        verify(revisionService).record(COHORT_ID, ReportTargetType.COMMENT, COMMENT_ID, AUTHOR_ID,
                new ContentVersion(null, "Texto original", "TEXT"));
    }

    @Test
    @DisplayName("Reenviar el mismo texto no cambia el formato de un comentario viejo")
    void sameTextKeepsTheLegacyFormat() {
        comment.setContentFormat("TEXT");

        service.edit(COMMENT_ID, new UpdateCommentRequest("Texto original"), AUTHOR);

        assertThat(comment.getContentFormat()).isEqualTo("TEXT");
        verify(comments, never()).save(any());
    }
}
