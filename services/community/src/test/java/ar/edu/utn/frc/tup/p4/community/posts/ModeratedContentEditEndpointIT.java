package ar.edu.utn.frc.tup.p4.community.posts;

import static ar.edu.utn.frc.tup.p4.community.support.IdentityRequests.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * An author cannot edit moderated content: a hidden answer or comment answers 409, and so does a comment under
 * a hidden answer. Inside a hidden post the edit answers 404 to whoever cannot open that post.
 */
class ModeratedContentEditEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String ANSWER_TEXT = "Respuesta";
    private static final String COMMENT_TEXT = "Comentario";
    private static final String EDITED = "Texto editado";
    private static final String STUDENT = "STUDENT";

    private final UUID answerAuthor = UUID.randomUUID();
    private final UUID commentAuthor = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();

    @BeforeEach
    void seedAnAnswerWithItsComment() {
        final UUID forumId = UUID.randomUUID();
        final UUID postAuthor = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, postAuthor);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown, "
                + "status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, postAuthor);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, answerAuthor, ANSWER_TEXT);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, ?)", commentId, cohortId, postId, answerId, commentAuthor, COMMENT_TEXT);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of(STUDENT));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
    }

    private void hideAnswer() {
        jdbc.update("UPDATE post_answers SET is_hidden = true WHERE id = ?", answerId);
    }

    private void hidePost() {
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);
    }

    private ResultActions editAnswer(final UUID user, final String role, final String body) throws Exception {
        return mvc.perform(patch(BASE + "/answers/{id}", answerId).with(asUser(user, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions editAnswerAsAuthor() throws Exception {
        return editAnswer(answerAuthor, STUDENT, "{\"content_markdown\":\"" + EDITED + "\"}");
    }

    private ResultActions editComment(final UUID user, final String role) throws Exception {
        return mvc.perform(patch(BASE + "/comments/{id}", commentId).with(asUser(user, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content_text\":\"" + EDITED + "\"}"));
    }

    private String answerText() {
        return jdbc.queryForObject("SELECT content_markdown FROM post_answers WHERE id = ?", String.class, answerId);
    }

    private String commentText() {
        return jdbc.queryForObject("SELECT content_text FROM post_comments WHERE id = ?", String.class, commentId);
    }

    @Test
    void theAuthorCannotEditTheirHiddenAnswer() throws Exception {
        hideAnswer();

        editAnswerAsAuthor().andExpect(status().isConflict());

        assertThat(answerText()).isEqualTo(ANSWER_TEXT);
    }

    @Test
    void theAuthorEditsTheAnswerAgainOnceItIsRestored() throws Exception {
        hideAnswer();
        jdbc.update("UPDATE post_answers SET is_hidden = false WHERE id = ?", answerId);

        editAnswerAsAuthor().andExpect(status().isOk());

        assertThat(answerText()).isEqualTo(EDITED);
    }

    @Test
    void aTeacherStillEditsAHiddenAnswerOfSomeoneElse() throws Exception {
        hideAnswer();

        editAnswer(UUID.randomUUID(), "GESTOR", "{\"content_markdown\":\"" + EDITED + "\",\"reason\":\"Limpieza\"}")
                .andExpect(status().isOk());

        assertThat(answerText()).isEqualTo(EDITED);
    }

    @Test
    void anAnswerInsideAHiddenPostIsNotFoundForItsAuthor() throws Exception {
        hidePost();

        editAnswerAsAuthor().andExpect(status().isNotFound());

        assertThat(answerText()).isEqualTo(ANSWER_TEXT);
    }

    @Test
    void aCommentInsideAHiddenPostIsNotFoundForItsAuthor() throws Exception {
        hidePost();

        editComment(commentAuthor, STUDENT).andExpect(status().isNotFound());

        assertThat(commentText()).isEqualTo(COMMENT_TEXT);
    }

    @Test
    void whoeverOpensAHiddenPostStillEditsTheirOwnComment() throws Exception {
        hidePost();
        final UUID teacher = UUID.randomUUID();
        jdbc.update("UPDATE post_comments SET author_user_id = ? WHERE id = ?", teacher, commentId);

        editComment(teacher, "GESTOR").andExpect(status().isOk());

        assertThat(commentText()).isEqualTo(EDITED);
    }

    @Test
    void theAuthorCannotEditTheirHiddenComment() throws Exception {
        jdbc.update("UPDATE post_comments SET is_hidden = true WHERE id = ?", commentId);

        editComment(commentAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(commentText()).isEqualTo(COMMENT_TEXT);
    }

    @Test
    void aCommentUnderAHiddenAnswerCannotBeEditedByItsAuthor() throws Exception {
        hideAnswer();

        editComment(commentAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(commentText()).isEqualTo(COMMENT_TEXT);
    }

    @Test
    void theAnswerAuthorStillEditsTheirOwnCommentUnderTheirHiddenAnswer() throws Exception {
        hideAnswer();
        jdbc.update("UPDATE post_comments SET author_user_id = ? WHERE id = ?", answerAuthor, commentId);

        editComment(answerAuthor, STUDENT).andExpect(status().isOk());

        assertThat(commentText()).isEqualTo(EDITED);
    }
}
