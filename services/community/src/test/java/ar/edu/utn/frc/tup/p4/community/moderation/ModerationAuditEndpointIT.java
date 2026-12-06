package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration test verifying moderation audit log persistence on third-party edits with PostgreSQL 16 container.
 */
@SuppressWarnings("PMD.CommentSize")
class ModerationAuditEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private PostAnswerJpaRepository postAnswerRepository;

    @Autowired
    private ObjectMapper objectMapper;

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
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Audit Test", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);

        PostEntity post = PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Original Question Title", "Original question markdown body", false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(postId);
        answer.setAuthorUserId(authorUserId);
        answer.setContentMarkdown("Original answer markdown body");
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
    @DisplayName("PATCH /posts/{id} por alumno moderador registra auditoria EDIT_TAGS con delegacion true")
    void patchPost_studentModeratorEditsTags_recordsAuditLog() throws Exception {
        UUID initialTagId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)
                VALUES (?, ?, 'Inicial', 'inicial', ?, 1)
                """, initialTagId, cohortId, authorUserId);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, initialTagId);

        String payload = """
                {
                    "tags": ["spring", "java"],
                    "reason": "Normalizacion de tags por moderador"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(2));

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT * FROM moderation_audit_logs WHERE target_id = ?", postId);
        assertThat(logs).hasSize(1);

        Map<String, Object> log = logs.get(0);
        assertThat(log.get("cohort_id")).isEqualTo(cohortId);
        assertThat(log.get("moderator_user_id")).isEqualTo(studentModeratorId);
        assertThat(log.get("moderator_system_role")).isEqualTo("STUDENT");
        assertThat(log.get("is_cohort_moderator_delegation")).isEqualTo(true);
        assertThat(log.get("target_type")).isEqualTo("POST");
        assertThat(log.get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_EDIT_TAGS);
        assertThat(log.get("reason")).isEqualTo("Normalizacion de tags por moderador");

        String detailsJson = String.valueOf(log.get("details"));
        JsonNode detailsNode = objectMapper.readTree(detailsJson);
        assertThat(detailsNode.has("before")).isTrue();
        assertThat(detailsNode.get("before").toString()).contains("inicial");
        assertThat(detailsNode.has("after")).isTrue();
        assertThat(detailsNode.get("after").toString()).contains("java", "spring");
    }

    @Test
    @DisplayName("PATCH /posts/{id} por docente registra auditoria EDIT_TITLE con delegacion false")
    void patchPost_professorEditsTitle_recordsAuditLog() throws Exception {
        String payload = """
                {
                    "title": "Nuevo Titulo Corregido por Docente",
                    "reason": "Mejora de redaccion del titulo"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Nuevo Titulo Corregido por Docente"));

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT * FROM moderation_audit_logs WHERE target_id = ?", postId);
        assertThat(logs).hasSize(1);

        Map<String, Object> log = logs.get(0);
        assertThat(log.get("cohort_id")).isEqualTo(cohortId);
        assertThat(log.get("moderator_user_id")).isEqualTo(professorUserId);
        assertThat(log.get("moderator_system_role")).isEqualTo("PROFESSOR");
        assertThat(log.get("is_cohort_moderator_delegation")).isEqualTo(false);
        assertThat(log.get("target_type")).isEqualTo("POST");
        assertThat(log.get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_EDIT_TITLE);
        assertThat(log.get("reason")).isEqualTo("Mejora de redaccion del titulo");

        String detailsJson = String.valueOf(log.get("details"));
        JsonNode detailsNode = objectMapper.readTree(detailsJson);
        assertThat(detailsNode.get("before").asText()).isEqualTo("Original Question Title");
        assertThat(detailsNode.get("after").asText()).isEqualTo("Nuevo Titulo Corregido por Docente");
    }

    @Test
    @DisplayName("PATCH /answers/{id} por docente registra auditoria EDIT_BODY de respuesta")
    void patchAnswer_professorEditsBody_recordsAuditLog() throws Exception {
        String payload = """
                {
                    "content_markdown": "Respuesta corregida por el docente",
                    "reason": "Explicacion pedagogica mas clara"
                }
                """;

        mvc.perform(patch("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_markdown").value("Respuesta corregida por el docente"));

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT * FROM moderation_audit_logs WHERE target_id = ?", answerId);
        assertThat(logs).hasSize(1);

        Map<String, Object> log = logs.get(0);
        assertThat(log.get("cohort_id")).isEqualTo(cohortId);
        assertThat(log.get("moderator_user_id")).isEqualTo(professorUserId);
        assertThat(log.get("moderator_system_role")).isEqualTo("PROFESSOR");
        assertThat(log.get("is_cohort_moderator_delegation")).isEqualTo(false);
        assertThat(log.get("target_type")).isEqualTo("ANSWER");
        assertThat(log.get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_EDIT_BODY);
        assertThat(log.get("reason")).isEqualTo("Explicacion pedagogica mas clara");

        String detailsJson = String.valueOf(log.get("details"));
        JsonNode detailsNode = objectMapper.readTree(detailsJson);
        assertThat(detailsNode.get("before").asText()).isEqualTo("Original answer markdown body");
        assertThat(detailsNode.get("after").asText()).isEqualTo("Respuesta corregida por el docente");
    }

    @Test
    @DisplayName("Ediciones por el propio autor no generan registros de auditoria de moderacion")
    void patch_authorSelfEdits_recordsNoAuditLog() throws Exception {
        String postPayload = """
                {
                    "title": "Titulo Modificado por Autor",
                    "content_markdown": "Contenido modificado por autor"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        String answerPayload = "{\"content_markdown\":\"Respuesta modificada por autor\"}";

        mvc.perform(patch("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(answerPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Edicion ajena sin campo reason retorna 422 y no persiste registros")
    void patch_thirdPartyWithoutReason_returns422AndNoLog() throws Exception {
        String postPayload = "{\"title\":\"Titulo sin motivo de moderacion\"}";

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        String answerPayload = "{\"content_markdown\":\"Respuesta sin motivo\"}";

        mvc.perform(patch("/api/community/answers/{answerId}", answerId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(answerPayload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Edicion combinada de titulo y contenido genera multiples filas de auditoria")
    void patchPost_professorCombinedEdit_recordsMultipleAuditLogs() throws Exception {
        String payload = """
                {
                    "title": "Titulo Actualizado en Edicion Combinada",
                    "content_markdown": "Cuerpo modificado en edicion combinada",
                    "reason": "Reestructuracion completa del post"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT * FROM moderation_audit_logs WHERE target_id = ? ORDER BY action ASC", postId);
        assertThat(logs).hasSize(2);
        assertThat(logs).extracting(row -> row.get("action"))
                .containsExactly(ModerationAuditLogEntity.ACTION_EDIT_BODY, ModerationAuditLogEntity.ACTION_EDIT_TITLE);
    }

    @Test
    @DisplayName("Edicion sin modificaciones reales no genera filas de auditoria")
    void patchPost_professorNoOpEdit_recordsNoAuditLogs() throws Exception {
        String payload = """
                {
                    "title": "Original Question Title",
                    "reason": "Intento de edicion sin cambios"
                }
                """;

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Edicion con reason superior a 500 caracteres retorna 422")
    void patch_reasonExceedsMaxLength_returns422() throws Exception {
        String longReason = "a".repeat(501);
        String payload = "{\"title\":\"Titulo Valido\",\"reason\":\"" + longReason + "\"}";

        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(professorUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }
}
