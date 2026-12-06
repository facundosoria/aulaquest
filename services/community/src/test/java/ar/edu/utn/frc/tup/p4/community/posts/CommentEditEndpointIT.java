package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * PATCH /comments/{id} against PostgreSQL 16: the author edits, the previous text
 * is kept in the revision history, and nobody else can.
 */
class CommentEditEndpointIT extends AbstractIntegrationTest {

    private final UUID author = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void seedComment() {
        cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Comment edit community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, author, "Pregunta con comentarios", "Contenido");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, author, "Texto original");
        when(cohortMembershipPort.findRole(cohortId, author)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, other)).thenReturn(Optional.of("STUDENT"));
    }

    @Test
    void authorEditsTheCommentAndThePreviousTextIsKept() throws Exception {
        patchAs(author, "{\"content_text\":\"Texto corregido\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(commentId.toString()))
                .andExpect(jsonPath("$.content_text").value("Texto corregido"));

        assertThat(jdbc.queryForObject("SELECT content_text FROM post_comments WHERE id = ?", String.class, commentId))
                .isEqualTo("Texto corregido");
        assertThat(jdbc.queryForObject("SELECT previous_content FROM content_revisions WHERE target_id = ? "
                + "AND target_type = 'COMMENT'", String.class, commentId)).isEqualTo("Texto original");
    }

    @Test
    void othersBlankTextAndHiddenCommentsAreRejected() throws Exception {
        patchAs(other, "{\"content_text\":\"Intento ajeno\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        patchAs(author, "{\"content_text\":\"   \"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        jdbc.update("UPDATE post_comments SET is_hidden = true WHERE id = ?", commentId);
        patchAs(author, "{\"content_text\":\"Texto nuevo\"}")
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT content_text FROM post_comments WHERE id = ?", String.class, commentId))
                .isEqualTo("Texto original");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_revisions", Integer.class)).isZero();
    }

    private ResultActions patchAs(final UUID caller, final String body) throws Exception {
        return mvc.perform(patch("/api/community/comments/{commentId}", commentId)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .accept(MediaType.APPLICATION_JSON));
    }
}
