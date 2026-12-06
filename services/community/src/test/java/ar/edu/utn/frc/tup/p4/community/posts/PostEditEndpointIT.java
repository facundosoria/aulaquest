package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration tests for PATCH and DELETE /posts and /answers using PostgreSQL 16 container.
 */
@SuppressWarnings("PMD.CommentSize")
class PostEditEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private PostAnswerJpaRepository postAnswerRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;
    private UUID studentModeratorId;
    private UUID regularStudentId;
    private UUID professorUserId;
    private UUID postId;
    private UUID answerId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        regularStudentId = UUID.randomUUID();
        professorUserId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(eq(cohortId), eq(authorUserId)))
                .thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(studentModeratorId)))
                .thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(regularStudentId)))
                .thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(professorUserId)))
                .thenReturn(Optional.of("PROFESSOR"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);

        PostEntity post = PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Original Question Title", "Original content markdown text", false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(postId);
        answer.setAuthorUserId(authorUserId);
        answer.setContentMarkdown("Original answer markdown");
        answer.setScore(0);
        answer.setUpvotesCount(0);
        answer.setDownvotesCount(0);
        answer.setAccepted(false);
        answer.setTeacherValidated(false);
        answer.setHidden(false);
        answer.setDeleted(false);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        postAnswerRepository.saveAndFlush(answer);

        jdbc.update("""
                INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, assigned_by_user_id)
                VALUES (?, ?, ?, ?)
                """, UUID.randomUUID(), cohortId, studentModeratorId, professorUserId);
    }

    @Test
    @DisplayName("PATCH /posts/{id} autor actualiza titulo, tags y contenido en PostgreSQL")
    void patchPost_asAuthor_success() throws Exception {
        UUID oldTagId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)
                VALUES (?, ?, 'Legacy', 'legacy', ?, 1)
                """, oldTagId, cohortId, authorUserId);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, oldTagId);

        String payload = """
                {
                    "title": "Titulo Actualizado por Autor",
                    "tags": ["java", "spring"],
                    "content_markdown": "Cuerpo modificado por autor"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.title").value("Titulo Actualizado por Autor"))
                .andExpect(jsonPath("$.content_markdown").value("Cuerpo modificado por autor"))
                .andExpect(jsonPath("$.tags.length()").value(2));

        PostEntity reloaded = postRepository.findById(postId).orElseThrow();
        assertThat(reloaded.getTitle()).isEqualTo("Titulo Actualizado por Autor");
        assertThat(reloaded.getContentMarkdown()).isEqualTo("Cuerpo modificado por autor");

        Integer legacyUsage = jdbc.queryForObject(
                "SELECT usage_count FROM tags WHERE id = ?", Integer.class, oldTagId);
        assertThat(legacyUsage).isZero();
    }

    @Test
    @DisplayName("PATCH /posts/{id} autor quita todas las etiquetas pasando lista vacia")
    void patchPost_asAuthor_emptyTagsRemovesAllTags() throws Exception {
        UUID oldTagId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)
                VALUES (?, ?, 'Legacy', 'legacy', ?, 1)
                """, oldTagId, cohortId, authorUserId);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, oldTagId);

        String payload = """
                {
                    "tags": []
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.tags.length()").value(0));

        Integer postTagsCount = jdbc.queryForObject(
                "SELECT count(*) FROM post_tags WHERE post_id = ?", Integer.class, postId);
        assertThat(postTagsCount).isZero();

        Integer usage = jdbc.queryForObject(
                "SELECT usage_count FROM tags WHERE id = ?", Integer.class, oldTagId);
        assertThat(usage).isZero();
    }

    @Test
    @DisplayName("PATCH /posts/{id} con mas de 5 tags responde 422")
    void patchPost_withMoreThanFiveTags_returns422() throws Exception {
        String payload = """
                {
                    "tags": ["t1", "t2", "t3", "t4", "t5", "t6"]
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    @DisplayName("PATCH /posts/{id} alumno moderador actualiza titulo y tags, pero 403 al tocar contenido")
    void patchPost_asStudentModerator_permissionsMatrix() throws Exception {
        String titleOnlyPayload = """
                {
                    "title": "Titulo Modificado por Moderador",
                    "tags": ["moderated"],
                    "reason": "Normalizacion de titulo y etiquetas"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(titleOnlyPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Titulo Modificado por Moderador"));

        String contentPayload = """
                {
                    "content_markdown": "Intento de cambiar contenido ajeno"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(contentPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PATCH /answers/{id} autor actualiza contenido de respuesta")
    void patchAnswer_asAuthor_success() throws Exception {
        String payload = "{\"content_markdown\":\"Respuesta actualizada exitosamente\"}";

        mvc.perform(patch("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(answerId.toString()))
                .andExpect(jsonPath("$.content_markdown").value("Respuesta actualizada exitosamente"))
                .andExpect(jsonPath("$.author.user_id").value(authorUserId.toString()))
                .andExpect(jsonPath("$.my_vote").value(0));

        PostAnswerEntity reloaded = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(reloaded.getContentMarkdown()).isEqualTo("Respuesta actualizada exitosamente");
    }

    @Test
    @DisplayName("DELETE /posts/{id} soft-delete preserva respuestas hijas en base de datos")
    void deletePost_asAuthor_preservesChildAnswers() throws Exception {
        mvc.perform(delete("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());

        PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.isDeleted()).isTrue();

        PostAnswerEntity childAnswer = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(childAnswer.isDeleted()).isFalse();
        assertThat(childAnswer.getPostId()).isEqualTo(postId);
    }

    @Test
    @DisplayName("DELETE /answers/{id} soft-delete marca is_deleted = true")
    void deleteAnswer_asAuthor_success() throws Exception {
        mvc.perform(delete("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());

        PostAnswerEntity answer = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answer.isDeleted()).isTrue();
    }

    @Test
    @DisplayName("DELETE /answers/{id} descuenta answers_count y la pregunta vuelve a Sin respuesta")
    void deleteAnswer_lastAnswer_returnsQuestionToUnansweredTab() throws Exception {
        jdbc.update("UPDATE posts SET answers_count = 1 WHERE id = ?", postId);
        final String unanswered = "/api/community/cohorts/{cohortId}/posts";

        mvc.perform(get(unanswered, cohortId).param("forum_id", forumId.toString()).param("tab", "unanswered")
                        .with(IdentityRequests.asUser(regularStudentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", not(hasItem(postId.toString()))));

        mvc.perform(delete("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT")))
                .andExpect(status().isNoContent());

        assertThat(postRepository.findById(postId).orElseThrow().getAnswersCount()).isZero();
        mvc.perform(get(unanswered, cohortId).param("forum_id", forumId.toString()).param("tab", "unanswered")
                        .with(IdentityRequests.asUser(regularStudentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", hasItem(postId.toString())))
                .andExpect(jsonPath("$.items[0].answers_count").value(0));
    }

    @Test
    @DisplayName("DELETE /answers/{id} repetido responde 404 y no deja el contador negativo")
    void deleteAnswer_twice_doesNotDecrementTwice() throws Exception {
        jdbc.update("UPDATE posts SET answers_count = 2 WHERE id = ?", postId);

        mvc.perform(delete("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT")))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT")))
                .andExpect(status().isNotFound());

        assertThat(postRepository.findById(postId).orElseThrow().getAnswersCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("DELETE /posts/{id} descuenta usage_count de sus etiquetas")
    void deletePost_releasesTagUsage() throws Exception {
        final UUID tagId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)
                VALUES (?, ?, 'Java', 'java', ?, 2)
                """, tagId, cohortId, authorUserId);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, tagId);

        mvc.perform(delete("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT")))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Post LOCKED responde 409 a alumno pero 200 a profesor")
    void patchPost_lockedPost_roleResolution() throws Exception {
        PostEntity post = postRepository.findById(postId).orElseThrow();
        post.setStatus("LOCKED");
        postRepository.saveAndFlush(post);

        String payload = "{\"title\":\"Nuevo Titulo En Locked\"}";

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        String profPayload = "{\"title\":\"Nuevo Titulo En Locked\",\"reason\":\"Intervencion docente\"}";

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Nuevo Titulo En Locked"));
    }

    @Test
    @DisplayName("DELETE /posts/{id} responde 403 cuando alumno no es autor")
    void deletePost_unauthorizedStudent_returns403() throws Exception {
        mvc.perform(delete("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(regularStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.isDeleted()).isFalse();
    }

    @Test
    @DisplayName("PATCH /posts/{id} respeta parametros page y size en la respuesta del hilo")
    void patchPost_withPagination_returnsRequestedSlice() throws Exception {
        UUID secondAnswerId = UUID.randomUUID();
        PostAnswerEntity secondAnswer = new PostAnswerEntity();
        secondAnswer.setId(secondAnswerId);
        secondAnswer.setPostId(postId);
        secondAnswer.setAuthorUserId(authorUserId);
        secondAnswer.setContentMarkdown("Segunda respuesta para paginacion");
        secondAnswer.setDeleted(false);
        secondAnswer.setAccepted(false);
        secondAnswer.setCreatedAt(Instant.now());
        secondAnswer.setUpdatedAt(Instant.now());
        postAnswerRepository.saveAndFlush(secondAnswer);

        String payload = "{\"title\":\"Titulo Actualizado Paginado\"}";

        mvc.perform(patch("/api/community/posts/{postId}?page=1&size=1", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Titulo Actualizado Paginado"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total_answers").value(2))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.answers.length()").value(1));
    }

    @Test
    @DisplayName("PATCH /posts/{id} valida titulo paritario con creacion (min 10, max 255, no blank)")
    void patchPost_titleValidationParity() throws Exception {
        // Less than 10 chars
        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Corto\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());

        // Blank spaces only
        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"             \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());

        // Valid long title (e.g. 200 chars)
        String validTitle = "A".repeat(200);
        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + validTitle + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(validTitle));
    }
}
