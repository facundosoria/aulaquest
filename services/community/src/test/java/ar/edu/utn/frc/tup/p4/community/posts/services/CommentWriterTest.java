package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The write transaction of a comment: what it stores and what it checks again once it holds the rows. */
class CommentWriterTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID POST_AUTHOR_ID = UUID.randomUUID();
    private static final UUID ANSWER_AUTHOR_ID = UUID.randomUUID();
    private static final UUID COMMENTER_ID = UUID.randomUUID();
    private static final UserIdentity COMMENTER = new UserIdentity(COMMENTER_ID, Set.of("STUDENT"));

    private PostJpaRepository posts;
    private PostAnswerJpaRepository answers;
    private PostCommentJpaRepository comments;
    private PostVisibilityService visibility;
    private CohortPermissionService permissions;
    private ForumMessageEvents events;
    private EditWindow editWindow;
    private CommentWriter writer;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        answers = mock(PostAnswerJpaRepository.class);
        comments = mock(PostCommentJpaRepository.class);
        visibility = mock(PostVisibilityService.class);
        permissions = mock(CohortPermissionService.class);
        events = mock(ForumMessageEvents.class);
        editWindow = mock(EditWindow.class);
        writer = new CommentWriter(posts, answers, comments, visibility, permissions, events, editWindow);

        post = PostTestFactory.createWithStatus(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, "OPEN", false);
        post.setTitle("T");
        post.setContentMarkdown("Texto de la pregunta");
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
    }

    private PostAnswerEntity givenAnswer(final boolean hidden) {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWER_AUTHOR_ID);
        answer.setContentMarkdown("Texto de la respuesta");
        answer.setHidden(hidden);
        when(answers.findById(ANSWER_ID)).thenReturn(Optional.of(answer));
        return answer;
    }

    private void assertCommentPostRejectedWith(final String type) {
        assertThatThrownBy(() -> writer.commentPost(POST_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT, "Hola", "MARKDOWN"))
                .isInstanceOfSatisfying(CommunityException.class, e -> assertThat(e.getType()).isEqualTo(type));
        verify(comments, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    @DisplayName("Guarda el comentario de una pregunta y avisa con el rol ya resuelto")
    void storesACommentOnAPost() {
        final Instant deadline = Instant.parse("2026-01-01T10:15:00Z");
        when(editWindow.editableUntil(any())).thenReturn(deadline);

        final PostCommentResponse response = writer.commentPost(
                POST_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT_MODERATOR, "@agente ayuda", "MARKDOWN");

        final ArgumentCaptor<PostCommentEntity> saved = ArgumentCaptor.forClass(PostCommentEntity.class);
        verify(comments).save(saved.capture());
        assertThat(saved.getValue().getCohortId()).isEqualTo(COHORT_ID);
        assertThat(saved.getValue().getPostId()).isEqualTo(POST_ID);
        assertThat(saved.getValue().getAnswerId()).isNull();
        assertThat(saved.getValue().getAuthorUserId()).isEqualTo(COMMENTER_ID);
        assertThat(saved.getValue().getContentText()).isEqualTo("@agente ayuda");
        assertThat(response.id()).isEqualTo(saved.getValue().getId());
        assertThat(response.editableUntil()).isEqualTo(deadline);
        verify(events).commentCreated(eq(post), eq(saved.getValue()),
                eq(new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.POST, POST_ID, POST_AUTHOR_ID, "T")),
                eq("Texto de la pregunta"), eq(COMMENTER), eq(CommunityRole.STUDENT_MODERATOR));
    }

    @Test
    @DisplayName("Guarda el comentario de una respuesta con la respuesta como destino y como texto padre")
    void storesACommentOnAnAnswer() {
        givenAnswer(false);

        writer.commentAnswer(ANSWER_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT, "Hola", "MARKDOWN");

        final ArgumentCaptor<PostCommentEntity> saved = ArgumentCaptor.forClass(PostCommentEntity.class);
        verify(comments).save(saved.capture());
        assertThat(saved.getValue().getAnswerId()).isEqualTo(ANSWER_ID);
        verify(events).commentCreated(eq(post), eq(saved.getValue()),
                eq(new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.ANSWER, ANSWER_ID, ANSWER_AUTHOR_ID, "T")),
                eq("Texto de la respuesta"), eq(COMMENTER), eq(CommunityRole.STUDENT));
    }

    @Test
    @DisplayName("Revalida con la fila leida: la publicacion se borro")
    void rejectsAPostDeletedAfterTheChecks() {
        post.setDeleted(true);

        assertCommentPostRejectedWith(ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Revalida con la fila leida: la publicacion ya no existe")
    void rejectsAMissingPost() {
        when(posts.findById(POST_ID)).thenReturn(Optional.empty());

        assertCommentPostRejectedWith(ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Revalida con la fila leida: moderacion oculto la publicacion")
    void rejectsAPostHiddenAfterTheChecks() {
        when(visibility.hidesFrom(post, COMMENTER)).thenReturn(true);

        assertCommentPostRejectedWith(ErrorTypes.NOT_FOUND);
    }

    @Test
    @DisplayName("Revalida con la fila leida: la publicacion cambio de cohorte")
    void rejectsAPostMovedToAnotherCohort() {
        post.setCohortId(UUID.randomUUID());

        assertCommentPostRejectedWith(ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("Revalida con la fila leida: la comunidad paso a solo lectura")
    void rejectsACommunityTurnedReadOnly() {
        doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(permissions).checkCommunityNotReadOnly(COHORT_ID);

        assertCommentPostRejectedWith(ErrorTypes.COMMUNITY_READ_ONLY);
    }

    @Test
    @DisplayName("Revalida con la fila leida: el hilo se bloqueo")
    void rejectsAThreadLockedAfterTheChecks() {
        post.setStatus("LOCKED");

        assertCommentPostRejectedWith(ErrorTypes.CONFLICT);
    }

    @Test
    @DisplayName("Una respuesta inexistente, borrada o sin post responde 404")
    void rejectsAMissingOrDeletedAnswer() {
        assertThatThrownBy(() -> writer.commentAnswer(ANSWER_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT, "Hola", "MARKDOWN"))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        givenAnswer(false).setDeleted(true);
        assertThatThrownBy(() -> writer.commentAnswer(ANSWER_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT, "Hola", "MARKDOWN"))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("Revalida con la fila leida: la respuesta se oculto para quien no puede verla")
    void rejectsAnAnswerHiddenFromTheCommenter() {
        givenAnswer(true);
        when(visibility.canViewHiddenContent(COMMENTER, ANSWER_AUTHOR_ID)).thenReturn(false);

        assertThatThrownBy(() -> writer.commentAnswer(ANSWER_ID, COHORT_ID, COMMENTER, CommunityRole.STUDENT, "Hola", "MARKDOWN"))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("Una respuesta oculta se comenta si quien comenta puede verla")
    void storesACommentOnAHiddenAnswerForWhoCanSeeIt() {
        givenAnswer(true);
        when(visibility.canViewHiddenContent(COMMENTER, ANSWER_AUTHOR_ID)).thenReturn(true);
        doNothing().when(permissions).checkCommunityNotReadOnly(COHORT_ID);

        writer.commentAnswer(ANSWER_ID, COHORT_ID, COMMENTER, CommunityRole.PROFESSOR, "Hola", "MARKDOWN");

        verify(comments).save(any(PostCommentEntity.class));
    }

    @Test
    @DisplayName("Un foro archivado rechaza el comentario con 409 dentro de la transaccion")
    void rejectsAnArchivedForum() {
        when(posts.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));

        assertCommentPostRejectedWith(ErrorTypes.FORUM_ARCHIVED);
    }

}
