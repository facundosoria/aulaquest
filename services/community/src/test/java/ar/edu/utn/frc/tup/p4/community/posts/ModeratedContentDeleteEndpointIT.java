package ar.edu.utn.frc.tup.p4.community.posts;

import static ar.edu.utn.frc.tup.p4.community.support.IdentityRequests.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * Deleting and accepting follow the same rule as editing: moderated content answers 409 to its author, and
 * inside a post the caller cannot open every write answers 404 before any permission check, so a hidden id
 * looks missing instead of forbidden.
 */
class ModeratedContentDeleteEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String STUDENT = "STUDENT";

    private final UUID postAuthor = UUID.randomUUID();
    private final UUID answerAuthor = UUID.randomUUID();
    private final UUID commentAuthor = UUID.randomUUID();
    private final UUID otherStudent = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();
    private final UUID commentFile = UUID.randomUUID();

    @BeforeEach
    void seedAThreadWithAnAnswerACommentAndAFile() {
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, postAuthor);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown, "
                + "status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, postAuthor);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, 'R')",
                answerId, postId, answerAuthor);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, 'C')", commentId, cohortId, postId, answerId, commentAuthor);
        jdbc.update("INSERT INTO post_attachments (id, post_id, answer_id, comment_id, filename, file_size, "
                + "content_type, s3_object_key, uploaded_by_user_id) VALUES (?, ?, NULL, ?, 'f.pdf', 1, "
                + "'application/pdf', 'k', ?)", commentFile, postId, commentId, commentAuthor);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of(STUDENT));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
    }

    private void hidePost() {
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);
    }

    private void hideAnswer() {
        jdbc.update("UPDATE post_answers SET is_hidden = true WHERE id = ?", answerId);
    }

    private void hideComment() {
        jdbc.update("UPDATE post_comments SET is_hidden = true WHERE id = ?", commentId);
    }

    private ResultActions remove(final String route, final UUID id, final UUID user, final String role)
            throws Exception {
        return mvc.perform(delete(BASE + route, id).with(asUser(user, role)));
    }

    private ResultActions accept(final UUID user) throws Exception {
        return mvc.perform(post(BASE + "/answers/{id}/accept", answerId).with(asUser(user, STUDENT)));
    }

    private boolean deleted(final String table, final UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_deleted FROM " + table + " WHERE id = ?",
                Boolean.class, id));
    }

    private int files() {
        return jdbc.queryForObject("SELECT count(*) FROM post_attachments WHERE id = ?", Integer.class, commentFile);
    }

    @Test
    void theAuthorCannotDeleteTheirHiddenAnswer() throws Exception {
        hideAnswer();

        remove("/answers/{id}", answerId, answerAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(deleted("post_answers", answerId)).isFalse();
    }

    @Test
    void theAuthorCannotDeleteTheirHiddenComment() throws Exception {
        hideComment();

        remove("/comments/{id}", commentId, commentAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(deleted("post_comments", commentId)).isFalse();
    }

    @Test
    void theAuthorCannotDeleteACommentUnderAnAnswerHiddenFromThem() throws Exception {
        hideAnswer();

        remove("/comments/{id}", commentId, commentAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(deleted("post_comments", commentId)).isFalse();
    }

    @Test
    void insideAHiddenPostItsAuthorsGetNotFoundOnEveryDelete() throws Exception {
        hidePost();

        remove("/posts/{id}", postId, postAuthor, STUDENT).andExpect(status().isNotFound());
        remove("/answers/{id}", answerId, answerAuthor, STUDENT).andExpect(status().isNotFound());
        remove("/comments/{id}", commentId, commentAuthor, STUDENT).andExpect(status().isNotFound());

        assertThat(deleted("posts", postId)).isFalse();
        assertThat(deleted("post_answers", answerId)).isFalse();
        assertThat(deleted("post_comments", commentId)).isFalse();
    }

    @Test
    void anotherStudentGetsNotFoundInsteadOfForbiddenInsideAHiddenPost() throws Exception {
        hidePost();

        remove("/posts/{id}", postId, otherStudent, STUDENT).andExpect(status().isNotFound());
        remove("/answers/{id}", answerId, otherStudent, STUDENT).andExpect(status().isNotFound());
        remove("/comments/{id}", commentId, otherStudent, STUDENT).andExpect(status().isNotFound());
        mvc.perform(patch(BASE + "/posts/{id}", postId).with(asUser(otherStudent, STUDENT))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Otro titulo\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anotherStudentGetsNotFoundOnAHiddenAnswerOrCommentTheyCannotSee() throws Exception {
        hideAnswer();
        hideComment();

        remove("/answers/{id}", answerId, otherStudent, STUDENT).andExpect(status().isNotFound());
        remove("/comments/{id}", commentId, otherStudent, STUDENT).andExpect(status().isNotFound());
        mvc.perform(patch(BASE + "/answers/{id}", answerId).with(asUser(otherStudent, STUDENT))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content_markdown\":\"Otro\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(BASE + "/comments/{id}", commentId).with(asUser(otherStudent, STUDENT))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content_text\":\"Otro\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anotherStudentStillGetsForbiddenOnVisibleContent() throws Exception {
        remove("/answers/{id}", answerId, otherStudent, STUDENT).andExpect(status().isForbidden());
        remove("/comments/{id}", commentId, otherStudent, STUDENT).andExpect(status().isForbidden());
    }

    @Test
    void aTeacherStillDeletesAHiddenAnswerOfSomeoneElse() throws Exception {
        hideAnswer();

        remove("/answers/{id}", answerId, UUID.randomUUID(), "GESTOR").andExpect(status().isNoContent());

        assertThat(deleted("post_answers", answerId)).isTrue();
    }

    @Test
    void authorsStillDeleteTheirVisibleContent() throws Exception {
        remove("/comments/{id}", commentId, commentAuthor, STUDENT).andExpect(status().isNoContent());
        remove("/answers/{id}", answerId, answerAuthor, STUDENT).andExpect(status().isNoContent());
        remove("/posts/{id}", postId, postAuthor, STUDENT).andExpect(status().isNoContent());

        assertThat(deleted("post_comments", commentId)).isTrue();
        assertThat(deleted("post_answers", answerId)).isTrue();
        assertThat(deleted("posts", postId)).isTrue();
    }

    @Test
    void aHiddenAnswerCannotBeAcceptedAndLooksMissingToEveryStudent() throws Exception {
        hideAnswer();

        accept(postAuthor).andExpect(status().isNotFound());
        accept(otherStudent).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT is_accepted FROM post_answers WHERE id = ?", Boolean.class, answerId))
                .isFalse();
    }

    @Test
    void aStudentModeratorWhoAskedSeesTheHiddenAnswerAndCannotAcceptIt() throws Exception {
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, postAuthor, otherStudent);
        hideAnswer();

        accept(postAuthor).andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT is_accepted FROM post_answers WHERE id = ?", Boolean.class, answerId))
                .isFalse();
    }

    @Test
    void theQuestionAuthorStillAcceptsAVisibleAnswer() throws Exception {
        accept(postAuthor).andExpect(status().isOk());
    }

    @Test
    void theAuthorCannotDeleteTheFileOfTheirHiddenComment() throws Exception {
        hideComment();

        remove("/attachments/{id}", commentFile, commentAuthor, STUDENT).andExpect(status().isConflict());

        assertThat(files()).isOne();
    }

    @Test
    void theAuthorStillDeletesTheFileOfTheirVisibleComment() throws Exception {
        remove("/attachments/{id}", commentFile, commentAuthor, STUDENT).andExpect(status().isNoContent());

        assertThat(files()).isZero();
    }
}
