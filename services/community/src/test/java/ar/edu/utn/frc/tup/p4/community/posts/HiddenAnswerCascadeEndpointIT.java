package ar.edu.utn.frc.tup.p4.community.posts;

import static ar.edu.utn.frc.tup.p4.community.support.IdentityRequests.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * What hangs from a hidden answer is masked with it: its comments, their attachments and the agent notes
 * they or the answer triggered, for whoever cannot see that answer.
 */
class HiddenAnswerCascadeEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String COMMENT = "Comentario bajo la respuesta";
    private static final String NOTE = "Nota sobre el comentario";
    private static final String ANSWER_COMMENT = "$.answers[0].comments[0]";

    private final UUID answerAuthor = UUID.randomUUID();
    private final UUID commentAuthor = UUID.randomUUID();
    private final UUID reader = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();
    private final UUID attachmentId = UUID.randomUUID();

    @BeforeEach
    void seedHiddenAnswerWithItsComment() {
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, reader);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown, "
                + "status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, reader);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_hidden) "
                + "VALUES (?, ?, ?, 'Respuesta', true)", answerId, postId, answerAuthor);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, ?)", commentId, cohortId, postId, answerId, commentAuthor, COMMENT);
        jdbc.update("INSERT INTO post_attachments (id, post_id, comment_id, filename, file_size, content_type, "
                + "s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, 'c.pdf', 1, 'application/pdf', 'attachments/k', ?)",
                attachmentId, postId, commentId, commentAuthor);
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, trigger_id, "
                + "requested_by_user_id, status, reply_markdown) VALUES (?, ?, ?, ?, ?, 'COMMENT', ?, ?, 'READY', ?)",
                UUID.randomUUID(), cohortId, postId, answerId, commentId, commentId, commentAuthor, NOTE);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
        when(storagePort.presignGet(any(), any(), any()))
                .thenReturn(new PresignedUrlDto("http://garage/get", Instant.now().plusSeconds(60)));
    }

    private ResultActions thread(final UUID user, final String role) throws Exception {
        return mvc.perform(get(BASE + "/posts/{id}", postId).with(asUser(user, role)))
                .andExpect(status().isOk());
    }

    private ResultActions download(final UUID user) throws Exception {
        return mvc.perform(get(BASE + "/attachments/{id}/download-url", attachmentId).with(asUser(user, "STUDENT")));
    }

    @Test
    void aReaderSeesNothingThatHangsFromAHiddenAnswer() throws Exception {
        thread(reader, "STUDENT")
                .andExpect(jsonPath(ANSWER_COMMENT + ".is_hidden").value(true))
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").doesNotExist())
                .andExpect(jsonPath(ANSWER_COMMENT + ".attachments").isEmpty())
                .andExpect(jsonPath("$.agent_notes[0].is_hidden").value(true))
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").doesNotExist());

        mvc.perform(get(BASE + "/posts/{id}/agent-notes", postId).with(asUser(reader, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].is_hidden").value(true))
                .andExpect(jsonPath("$.items[0].content_markdown").doesNotExist());
        download(reader).andExpect(status().isNotFound());
    }

    @Test
    void theAnswerAuthorAndATeacherStillReadTheComment() throws Exception {
        thread(answerAuthor, "STUDENT").andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT));
        thread(UUID.randomUUID(), "GESTOR")
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT))
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").value(NOTE));
        download(answerAuthor).andExpect(status().isOk());
    }

    @Test
    void theCommentAuthorKeepsReadingTheirOwnComment() throws Exception {
        thread(commentAuthor, "STUDENT")
                .andExpect(jsonPath(ANSWER_COMMENT + ".is_hidden").value(false))
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT));
        download(commentAuthor).andExpect(status().isOk());
    }

    @Test
    void restoringTheAnswerShowsEverythingAgain() throws Exception {
        jdbc.update("UPDATE post_answers SET is_hidden = false WHERE id = ?", answerId);

        thread(reader, "STUDENT")
                .andExpect(jsonPath(ANSWER_COMMENT + ".is_hidden").value(false))
                .andExpect(jsonPath(ANSWER_COMMENT + ".content_text").value(COMMENT))
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").value(NOTE));
        download(reader).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?", Boolean.class, commentId))
                .isFalse();
    }
}
