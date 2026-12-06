package ar.edu.utn.frc.tup.p4.community.posts;

import static ar.edu.utn.frc.tup.p4.community.support.IdentityRequests.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Soft-deleted content takes down what hangs from it: a deleted post no longer opens for whoever does
 * not moderate, and the comments, attachments and notes of a deleted answer are masked for everyone.
 */
class DeletedContentEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String STUDENT = "STUDENT";
    private static final String GESTOR = "GESTOR";
    private static final String COMMENT = "Comentario bajo la respuesta";
    private static final String DIRECT_COMMENT = "Comentario directo";
    private static final String NOTE = "Nota sobre el comentario";
    private static final String ANSWER_COMMENT = "$.answers[0].comments[0]";

    private final UUID author = UUID.randomUUID();
    private final UUID commentAuthor = UUID.randomUUID();
    private final UUID reader = UUID.randomUUID();
    private final UUID moderator = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();
    private final UUID directCommentId = UUID.randomUUID();
    private final UUID attachmentId = UUID.randomUUID();

    @BeforeEach
    void seedThread() {
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, moderator, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown, "
                + "status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, author);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) "
                + "VALUES (?, ?, ?, 'Respuesta')", answerId, postId, author);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, ?)", commentId, cohortId, postId, answerId, commentAuthor, COMMENT);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?)", directCommentId, cohortId, postId, commentAuthor, DIRECT_COMMENT);
        jdbc.update("INSERT INTO post_attachments (id, post_id, comment_id, filename, file_size, content_type, "
                + "s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, 'c.pdf', 1, 'application/pdf', 'attachments/k', ?)",
                attachmentId, postId, commentId, commentAuthor);
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, trigger_id, "
                + "requested_by_user_id, status, reply_markdown) VALUES (?, ?, ?, ?, ?, 'COMMENT', ?, ?, 'READY', ?)",
                UUID.randomUUID(), cohortId, postId, answerId, commentId, commentId, commentAuthor, NOTE);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of(STUDENT));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
        when(storagePort.presignGet(any(), any(), any()))
                .thenReturn(new PresignedUrlDto("http://garage/get", Instant.now().plusSeconds(60)));
    }

    private void deletePost() {
        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);
    }

    private void deleteAnswer() {
        jdbc.update("UPDATE post_answers SET is_deleted = true WHERE id = ?", answerId);
    }

    private ResultActions openThread(final UUID user, final String role) throws Exception {
        return mvc.perform(get(BASE + "/posts/{id}", postId).with(asUser(user, role)));
    }

    private ResultActions thread(final UUID user, final String role) throws Exception {
        return openThread(user, role).andExpect(status().isOk());
    }

    private ResultActions download(final UUID user, final String role) throws Exception {
        return mvc.perform(get(BASE + "/attachments/{id}/download-url", attachmentId).with(asUser(user, role)));
    }

    private ResultActions editComment() throws Exception {
        return mvc.perform(patch(BASE + "/comments/{id}", commentId).with(asUser(commentAuthor, STUDENT))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_text\":\"Cambiado\"}"));
    }

    private ResultActions expectMaskedComment(final ResultActions thread) throws Exception {
        return thread
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").doesNotExist())
                .andExpect(jsonPath(ANSWER_COMMENT + ".attachments").isEmpty())
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").doesNotExist());
    }

    @Test
    void aDeletedPostDoesNotOpenForWhoeverDoesNotModerate() throws Exception {
        deletePost();

        openThread(reader, STUDENT).andExpect(status().isNotFound());
        openThread(author, STUDENT).andExpect(status().isNotFound());
        openThread(commentAuthor, STUDENT).andExpect(status().isNotFound());
    }

    @Test
    void moderationKeepsOpeningADeletedPostToAudit() throws Exception {
        deletePost();

        thread(moderator, STUDENT)
                .andExpect(jsonPath("$.is_deleted").value(true))
                .andExpect(jsonPath("$.content_markdown").doesNotExist())
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT));
        thread(UUID.randomUUID(), GESTOR)
                .andExpect(jsonPath("$.is_deleted").value(true))
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT));
    }

    @Test
    void aDeletedAnswerMasksWhatHangsFromItForEveryone() throws Exception {
        deleteAnswer();

        expectMaskedComment(thread(reader, STUDENT));
        expectMaskedComment(thread(commentAuthor, STUDENT));
        expectMaskedComment(thread(moderator, STUDENT));
        expectMaskedComment(thread(UUID.randomUUID(), GESTOR));
    }

    @Test
    void aDeletedAnswerDoesNotAffectTheDirectComments() throws Exception {
        deleteAnswer();

        thread(reader, STUDENT).andExpect(jsonPath("$.comments[0].content_text").value(DIRECT_COMMENT));
    }

    @Test
    void attachmentsUnderADeletedAnswerAnswer404ToEveryone() throws Exception {
        download(reader, STUDENT).andExpect(status().isOk());

        deleteAnswer();

        download(reader, STUDENT).andExpect(status().isNotFound());
        download(commentAuthor, STUDENT).andExpect(status().isNotFound());
        download(UUID.randomUUID(), GESTOR).andExpect(status().isNotFound());
    }

    @Test
    void aCommentUnderADeletedAnswerTakesNoNewAttachments() throws Exception {
        when(storagePort.presignPut(any(), any(), anyLong(), any()))
                .thenReturn(new PresignedUrlDto("http://garage/put", Instant.now().plusSeconds(60)));
        deleteAnswer();

        mvc.perform(post(BASE + "/comments/{id}/attachments/upload-url", commentId)
                        .with(asUser(commentAuthor, STUDENT)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"a.pdf\",\"content_type\":\"application/pdf\",\"size\":100}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aCommentUnderADeletedAnswerCannotBeEdited() throws Exception {
        deleteAnswer();

        editComment().andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT content_text FROM post_comments WHERE id = ?", String.class, commentId))
                .isEqualTo(COMMENT);
    }

    @Test
    void aCommentUnderADeletedAnswerCannotBeModerated() throws Exception {
        deleteAnswer();

        for (final ResultActions moderated : List.of(moderateComment(moderator, STUDENT),
                moderateComment(UUID.randomUUID(), GESTOR))) {
            moderated.andExpect(status().isNotFound());
        }
        assertThat(jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?", Boolean.class, commentId))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs WHERE target_id = ?",
                Integer.class, commentId)).isZero();
    }

    @Test
    void nothingInsideADeletedPostCanBeReported() throws Exception {
        deletePost();

        for (final String target : List.of("{\"target_type\":\"COMMENT\",\"target_id\":\"" + commentId + "\"",
                "{\"target_type\":\"ANSWER\",\"target_id\":\"" + answerId + "\"")) {
            mvc.perform(post(BASE + "/cohorts/{id}/reports", cohortId).with(asUser(moderator, STUDENT))
                            .contentType(MediaType.APPLICATION_JSON).content(target + ",\"reason\":\"SPAM\"}"))
                    .andExpect(status().isNotFound());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class)).isZero();
    }

    private ResultActions moderateComment(final UUID user, final String role) throws Exception {
        return mvc.perform(post(BASE + "/comments/{id}/moderation", commentId).with(asUser(user, role))
                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"HIDE\",\"reason\":\"spam\"}"));
    }

    @Test
    void theDataStaysInTheDatabase() throws Exception {
        deleteAnswer();
        thread(reader, STUDENT);

        jdbc.update("UPDATE post_answers SET is_deleted = false WHERE id = ?", answerId);

        thread(reader, STUDENT)
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT))
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").value(NOTE));
    }
}
