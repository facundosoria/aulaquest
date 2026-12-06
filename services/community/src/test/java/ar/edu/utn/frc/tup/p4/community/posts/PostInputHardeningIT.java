package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Hostile input on the post surface: an answer or a comment carrying a NUL character, which PostgreSQL rejects
 * in TEXT columns, must answer the 422 validation problem instead of a 500.
 */
class PostInputHardeningIT extends AbstractIntegrationTest {

    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID studentId;
    private UUID postId;
    private UUID answerId;

    @BeforeEach
    void setUp() {
        final UUID cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Cohort", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, authorId, "Una respuesta");
    }

    @Test
    @DisplayName("Una respuesta con NUL responde 422 con el problema de validacion y no se guarda")
    void answerWithNulIsRejected() throws Exception {
        final Integer before = jdbc.queryForObject("SELECT count(*) FROM post_answers", Integer.class);

        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"hola\\u0000mundo\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED))
                .andExpect(jsonPath("$.errors[0].field").value("content_markdown"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_answers", Integer.class)).isEqualTo(before);
    }

    @Test
    @DisplayName("Un comentario con NUL, en un post o en una respuesta, responde 422 y no se guarda")
    void commentWithNulIsRejected() throws Exception {
        for (String path : new String[] {"/posts/" + postId + "/comments", "/answers/" + answerId + "/comments"}) {
            mvc.perform(post("/api/community" + path)
                            .with(IdentityRequests.asUser(studentId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content_text\":\"hola\\u0000mundo\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.type").value(VALIDATION_FAILED))
                    .andExpect(jsonPath("$.errors[0].field").value("content_text"));
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_comments", Integer.class)).isZero();
    }
}
