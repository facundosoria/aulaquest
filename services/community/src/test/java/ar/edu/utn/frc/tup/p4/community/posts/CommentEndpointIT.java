package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Integration test (PostgreSQL 16) for the comment endpoints of HU-C2.5.
 */
class CommentEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private PostAnswerJpaRepository answerRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID cohortId;
    private UUID postAuthorId;
    private UUID commenterId;
    private UUID answerAuthorId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        postAuthorId = UUID.randomUUID();
        commenterId = UUID.randomUUID();
        answerAuthorId = UUID.randomUUID();
        postId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", postAuthorId);
        final PostEntity question = PostTestFactory.createWithForum(
                postId, cohortId, forumId, postAuthorId, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", false);
        question.setStatus("OPEN");
        postRepository.saveAndFlush(question);
    }

    @Test
    @DisplayName("POST /posts/{id}/comments crea el comentario y responde 201")
    void commentOnQuestionCreatesComment() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Probaste con un Optional?\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_id").value(postId.toString()))
                .andExpect(jsonPath("$.answer_id").doesNotExist())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(commenterId.toString()))
                .andExpect(jsonPath("$.content_text").value("Probaste con un Optional?"))
                .andExpect(jsonPath("$.is_deleted").value(false));

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT post_id, answer_id, author_user_id, content_text, is_deleted FROM post_comments");
        assertThat(row.get("post_id")).isEqualTo(postId);
        assertThat(row.get("answer_id")).isNull();
        assertThat(row.get("author_user_id")).isEqualTo(commenterId);
        assertThat(row.get("content_text")).isEqualTo("Probaste con un Optional?");
        assertThat(row.get("is_deleted")).isEqualTo(false);
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 422 con texto de mas de 1000 caracteres")
    void commentTooLongReturnsUnprocessable() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"" + "a".repeat(1001) + "\"}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_comments", Integer.class)).isZero();
    }

    @Test
    @DisplayName("POST /posts/{id}/comments acepta exactamente 1000 caracteres")
    void commentOfMaxLengthIsAccepted() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"" + "a".repeat(1000) + "\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 422 con texto en blanco")
    void blankCommentReturnsUnprocessable() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"   \"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 403 sin can_reply (no miembro de la cohorte)")
    void commentWithoutReplyPermissionReturnsForbidden() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, commenterId)).thenReturn(Optional.empty());

        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_comments", Integer.class)).isZero();
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 404 cuando la publicacion no existe")
    void commentOnMissingPostReturnsNotFound() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", UUID.randomUUID())
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isNotFound());
    }

    private UUID saveAnswer(final boolean deleted) {
        return saveAnswer(deleted, false);
    }

    private UUID saveAnswer(final boolean deleted, final boolean hidden) {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setHidden(hidden);
        answer.setId(UUID.randomUUID());
        answer.setPostId(postId);
        answer.setAuthorUserId(answerAuthorId);
        answer.setContentMarkdown("Una respuesta");
        answer.setDeleted(deleted);
        answer.setCreatedAt(java.time.Instant.now());
        answer.setUpdatedAt(java.time.Instant.now());
        return answerRepository.saveAndFlush(answer).getId();
    }

    @Test
    @DisplayName("POST /answers/{id}/comments crea el comentario sobre la respuesta y responde 201")
    void commentOnAnswerCreatesComment() throws Exception {
        final UUID answerId = saveAnswer(false);

        mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Buena respuesta\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_id").value(postId.toString()))
                .andExpect(jsonPath("$.answer_id").value(answerId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(commenterId.toString()))
                .andExpect(jsonPath("$.content_text").value("Buena respuesta"));

        final Map<String, Object> row = jdbc.queryForMap("SELECT post_id, answer_id FROM post_comments");
        assertThat(row.get("post_id")).isEqualTo(postId);
        assertThat(row.get("answer_id")).isEqualTo(answerId);
    }

    @Test
    @DisplayName("POST /answers/{id}/comments responde 404 si la respuesta no existe o esta borrada")
    void commentOnMissingOrDeletedAnswerReturnsNotFound() throws Exception {
        for (final UUID answerId : new UUID[] {UUID.randomUUID(), saveAnswer(true)}) {
            mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                            .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content_text\":\"Hola\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("POST /answers/{id}/comments responde 422 con texto invalido y 403 sin can_reply")
    void commentOnAnswerValidatesAndAuthorizes() throws Exception {
        final UUID answerId = saveAnswer(false);
        mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"" + "a".repeat(1001) + "\"}"))
                .andExpect(status().isUnprocessableEntity());

        when(cohortMembershipPort.findRole(cohortId, commenterId)).thenReturn(Optional.empty());
        mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isForbidden());
    }

    private int commentOnAnswerStatus(final UUID answerId, final UUID actor, final String role) throws Exception {
        return mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                        .with(IdentityRequests.asUser(actor, role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("POST /answers/{id}/comments responde 404 y no emite evento si la respuesta esta oculta")
    void commentOnHiddenAnswerReturnsNotFoundForRegularUsers() throws Exception {
        final UUID answerId = saveAnswer(false, true);

        assertThat(commentOnAnswerStatus(answerId, commenterId, "STUDENT")).isEqualTo(404);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_comments", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
    }

    @Test
    @DisplayName("POST /answers/{id}/comments sobre una respuesta oculta sigue siendo posible para su autor y el staff")
    void commentOnHiddenAnswerIsAllowedForAuthorAndStaff() throws Exception {
        final UUID answerId = saveAnswer(false, true);

        assertThat(commentOnAnswerStatus(answerId, answerAuthorId, "STUDENT")).isEqualTo(201);
        when(cohortMembershipPort.findRole(cohortId, commenterId)).thenReturn(Optional.of("PROFESSOR"));
        assertThat(commentOnAnswerStatus(answerId, commenterId, "PROFESSOR")).isEqualTo(201);
    }

    @Test
    @DisplayName("POST comments permite a un estudiante moderador comentar una pregunta y una respuesta ocultas")
    void studentModeratorCanCommentHiddenContent() throws Exception {
        final PostEntity question = postRepository.findById(postId).orElseThrow();
        question.setStatus("HIDDEN");
        postRepository.saveAndFlush(question);
        final UUID answerId = saveAnswer(false, true);
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                + "(cohort_id, student_user_id, assigned_by_user_id, expires_at) "
                + "VALUES (?, ?, ?, now() + interval '1 day')", cohortId, commenterId, postAuthorId);

        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isCreated());
        assertThat(commentOnAnswerStatus(answerId, commenterId, "STUDENT")).isEqualTo(201);
    }

    private void lockPost() {
        final PostEntity question = postRepository.findById(postId).orElseThrow();
        question.setStatus("LOCKED");
        postRepository.saveAndFlush(question);
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 409 si la pregunta esta LOCKED")
    void commentOnLockedQuestionReturnsConflict() throws Exception {
        lockPost();

        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_comments", Integer.class)).isZero();
    }

    @Test
    @DisplayName("POST /posts/{id}/comments admite comentarios en preguntas CLOSED y DUPLICATE (solo LOCKED bloquea)")
    void commentOnClosedAndDuplicateQuestionsIsAllowed() throws Exception {
        for (final String questionStatus : new String[] {"CLOSED", "DUPLICATE"}) {
            final PostEntity question = postRepository.findById(postId).orElseThrow();
            question.setStatus(questionStatus);
            postRepository.saveAndFlush(question);

            mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                            .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content_text\":\"Hola\"}"))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    @DisplayName("POST /answers/{id}/comments responde 409 si la pregunta de la respuesta esta LOCKED")
    void commentOnAnswerOfLockedQuestionReturnsConflict() throws Exception {
        final UUID answerId = saveAnswer(false);
        lockPost();

        mvc.perform(post("/api/community/answers/{answerId}/comments", answerId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /posts/{id}/comments responde 409 si la comunidad esta en READ_ONLY")
    void commentWhenCohortReadOnlyReturnsConflict() throws Exception {
        final CohortCommunityEntity cohort = cohortRepository.findByCohortId(cohortId).orElseThrow();
        cohort.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(cohort);

        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Hola\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    private String comment(final String path, final UUID targetId, final UUID actor) throws Exception {
        return mvc.perform(post(path, targetId)
                        .with(IdentityRequests.asUser(actor, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Un comentario\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private Map<String, Object> singleOutboxPayload() throws Exception {
        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT message_key, event_type, payload FROM outbox_events");
        assertThat(row.get("event_type")).isEqualTo("COMMUNITY_COMMENT_RECEIVED");
        return objectMapper.readValue(String.valueOf(row.get("payload")), new TypeReference<>() { });
    }

    @Test
    @DisplayName("Comentar la pregunta de otro escribe COMMUNITY_COMMENT_RECEIVED para el autor de la pregunta")
    void commentOnQuestionEmitsEventForQuestionAuthor() throws Exception {
        final String body = comment("/api/community/posts/{id}/comments", postId, commenterId);
        final String commentId = objectMapper.readTree(body).get("id").asText();

        final Map<String, Object> envelope = singleOutboxPayload();
        @SuppressWarnings("unchecked")
        final Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload.get("recipient_user_id")).isEqualTo(postAuthorId.toString());
        assertThat(payload.get("actor_user_id")).isEqualTo(commenterId.toString());
        assertThat(payload.get("target_type")).isEqualTo("POST");
        assertThat(payload.get("target_id")).isEqualTo(postId.toString());
        assertThat(payload.get("comment_id")).isEqualTo(commentId);
        assertThat(payload.get("post_id")).isEqualTo(postId.toString());
    }

    @Test
    @DisplayName("Comentar la respuesta de otro escribe COMMUNITY_COMMENT_RECEIVED para el autor de la respuesta")
    void commentOnAnswerEmitsEventForAnswerAuthor() throws Exception {
        final UUID answerId = saveAnswer(false);
        comment("/api/community/answers/{id}/comments", answerId, commenterId);

        final Map<String, Object> envelope = singleOutboxPayload();
        @SuppressWarnings("unchecked")
        final Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload.get("recipient_user_id")).isEqualTo(answerAuthorId.toString());
        assertThat(payload.get("target_type")).isEqualTo("ANSWER");
        assertThat(payload.get("target_id")).isEqualTo(answerId.toString());
    }

    @Test
    @DisplayName("Comentar el propio contenido no escribe nada en el outbox (sin autoaviso)")
    void commentOnOwnContentDoesNotEmitEvent() throws Exception {
        comment("/api/community/posts/{id}/comments", postId, postAuthorId);
        final UUID answerId = saveAnswer(false);
        comment("/api/community/answers/{id}/comments", answerId, answerAuthorId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
    }

    private UUID createComment() throws Exception {
        final String body = comment("/api/community/posts/{id}/comments", postId, commenterId);
        return UUID.fromString(objectMapper.readTree(body).get("id").asText());
    }

    @Test
    @DisplayName("DELETE /comments/{id} del propio autor hace borrado logico y responde 204")
    void deleteOwnCommentSoftDeletes() throws Exception {
        final UUID commentId = createComment();

        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT")))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject(
                "SELECT is_deleted FROM post_comments WHERE id = ?", Boolean.class, commentId)).isTrue();
    }

    @Test
    @DisplayName("DELETE /comments/{id} de un comentario ajeno responde 403 y no lo borra")
    void deleteSomeoneElsesCommentIsForbidden() throws Exception {
        final UUID commentId = createComment();

        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(postAuthorId, "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(postAuthorId, "ADMIN")))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject(
                "SELECT is_deleted FROM post_comments WHERE id = ?", Boolean.class, commentId)).isFalse();
    }

    @Test
    @DisplayName("DELETE /comments/{id} responde 404 si no existe o ya fue borrado")
    void deleteMissingOrDeletedCommentReturnsNotFound() throws Exception {
        mvc.perform(delete("/api/community/comments/{id}", UUID.randomUUID())
                        .with(IdentityRequests.asUser(commenterId, "STUDENT")))
                .andExpect(status().isNotFound());

        final UUID commentId = createComment();
        mvc.perform(delete("/api/community/comments/{id}", commentId)
                .with(IdentityRequests.asUser(commenterId, "STUDENT"))).andExpect(status().isNoContent());
        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /comments/{id} responde 409 si la comunidad esta en READ_ONLY")
    void deleteCommentWhenCohortReadOnlyReturnsConflict() throws Exception {
        final UUID commentId = createComment();
        final CohortCommunityEntity cohort = cohortRepository.findByCohortId(cohortId).orElseThrow();
        cohort.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(cohort);

        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(commenterId, "STUDENT")))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("DELETE /comments/{id} de un comentario ajeno en READ_ONLY responde 403 y no 409")
    void deleteSomeoneElsesCommentWhenCohortReadOnlyIsForbidden() throws Exception {
        final UUID commentId = createComment();
        final CohortCommunityEntity cohort = cohortRepository.findByCohortId(cohortId).orElseThrow();
        cohort.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(cohort);

        mvc.perform(delete("/api/community/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(postAuthorId, "STUDENT")))
                .andExpect(status().isForbidden());
    }
}
