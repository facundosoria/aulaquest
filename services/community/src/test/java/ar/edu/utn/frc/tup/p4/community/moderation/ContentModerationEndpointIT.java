package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration test with a PostgreSQL 16 container for the moderation
 * actions: POST /api/community/posts|answers|comments/{id}/moderation with
 * HIDE and RESTORE, their audit trail, the linked report resolution and the
 * COMMUNITY_CONTENT_MODERATED outbox event.
 */
class ContentModerationEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID cohortId;
    private UUID reporterId;
    private UUID authorId;
    private UUID studentModeratorId;
    private UUID studentId;
    private UUID adminId;
    private UUID postId;
    private UUID answerId;
    private UUID commentId;
    private UUID forumId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();
        commentId = UUID.randomUUID();
        forumId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Cohort", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido de la pregunta");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, authorId, "Respuesta");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, authorId, "Comentario");

        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, studentModeratorId, authorId);
        jdbc.update("DELETE FROM outbox_events");
    }

    private UUID insertReport(String targetType, UUID targetId) {
        UUID reportId = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, ?, ?, 'SPAM', 'PENDING', ?)",
                reportId, cohortId, targetType, targetId, reporterId, Timestamp.from(Instant.now()));
        return reportId;
    }

    private UUID insertReportFrom(UUID reporter, String targetType, UUID targetId, String status) {
        UUID reportId = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, ?, ?, 'SPAM', ?, ?)",
                reportId, cohortId, targetType, targetId, reporter, status, Timestamp.from(Instant.now()));
        return reportId;
    }

    private Map<String, Object> reportRow(UUID reportId) {
        return jdbc.queryForMap("SELECT status, reviewed_by_user_id, reviewed_at, resolution_notes "
                + "FROM content_reports WHERE id = ?", reportId);
    }

    private void setPostStatus(String status) {
        jdbc.update("UPDATE posts SET status = ? WHERE id = ?", status, postId);
    }

    private void setAnswerHidden(boolean hidden) {
        jdbc.update("UPDATE post_answers SET is_hidden = ? WHERE id = ?", hidden, answerId);
    }

    private String moderationBody(String action, String reason, UUID reportId) {
        String reportPart = reportId == null ? "" : ",\"report_id\":\"" + reportId + "\"";
        return "{\"action\":\"" + action + "\",\"reason\":\"" + reason + "\"" + reportPart + "}";
    }

    private UUID insertQuestion(UUID questionCohortId, String title, String status) {
        UUID id = UUID.randomUUID();
        UUID questionForumId = questionCohortId.equals(cohortId) ? forumId : UUID.randomUUID();
        if (!questionCohortId.equals(cohortId)) {
            cohortRepository.saveAndFlush(new CohortCommunityEntity(
                    UUID.randomUUID(), questionCohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Otra cohorte", "ACTIVE"));
            jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                    questionForumId, questionCohortId, "Otro foro", authorId);
        }
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, ?)",
                id, questionCohortId, questionForumId, authorId, title, "Contenido", status);
        return id;
    }

    private String duplicateBody(UUID canonicalId, UUID reportId) {
        String reportPart = reportId == null ? "" : ",\"report_id\":\"" + reportId + "\"";
        String canonicalPart = canonicalId == null ? "" : ",\"canonical_post_id\":\"" + canonicalId + "\"";
        return "{\"action\":\"DUPLICATE\",\"reason\":\"Ya fue respondida\"" + canonicalPart + reportPart + "}";
    }

    private org.springframework.test.web.servlet.ResultActions markDuplicate(UUID target, String body)
            throws Exception {
        return mvc.perform(post("/api/community/posts/{postId}/moderation", target)
                .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .accept(MediaType.APPLICATION_JSON));
    }

    private void assertPostUntouched() {
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
    }

    @Test
    @DisplayName("HIDE de una respuesta cierra su reporte, audita con delegacion y publica el evento")
    void hideAnswerResolvesReportAuditsAndPublishes() throws Exception {
        UUID reportId = insertReport("ANSWER", answerId);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Contenido ofensivo", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.target_id").value(answerId.toString()))
                .andExpect(jsonPath("$.action").value("HIDE"))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.report_id").value(reportId.toString()))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?",
                Boolean.class, answerId);
        assertThat(hidden).isTrue();

        Map<String, Object> report = jdbc.queryForMap("SELECT status, reviewed_by_user_id, resolution_notes "
                + "FROM content_reports WHERE id = ?", reportId);
        assertThat(report.get("status")).isEqualTo("RESOLVED");
        assertThat(report.get("reviewed_by_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(report.get("resolution_notes")).isEqualTo("Contenido ofensivo");

        Map<String, Object> audit = jdbc.queryForMap("SELECT moderator_user_id, moderator_system_role, "
                + "is_cohort_moderator_delegation, action, target_type, reason, details "
                + "FROM moderation_audit_logs");
        assertThat(audit.get("moderator_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(audit.get("moderator_system_role")).isEqualTo("STUDENT");
        assertThat(audit.get("is_cohort_moderator_delegation")).isEqualTo(Boolean.TRUE);
        assertThat(audit.get("action")).isEqualTo("HIDE_CONTENT");
        assertThat(audit.get("target_type")).isEqualTo("ANSWER");
        assertThat(audit.get("reason")).isEqualTo("Contenido ofensivo");

        JsonNode details = objectMapper.readTree(String.valueOf(audit.get("details")));
        assertThat(details.get("before").get("is_hidden").asBoolean()).isFalse();
        assertThat(details.get("after").get("is_hidden").asBoolean()).isTrue();

        Map<String, Object> outbox = jdbc.queryForMap("SELECT topic, message_key, event_type, payload "
                + "FROM outbox_events WHERE event_type = 'COMMUNITY_CONTENT_MODERATED'");
        assertThat(outbox.get("topic")).isEqualTo("community.events");
        assertThat(outbox.get("message_key")).isEqualTo(authorId.toString());
        assertThat(outbox.get("event_type")).isEqualTo("COMMUNITY_CONTENT_MODERATED");

        JsonNode payload = objectMapper.readTree(String.valueOf(outbox.get("payload")));
        JsonNode eventPayload = payload.get("payload");
        assertThat(eventPayload.get("recipient_user_id").asText()).isEqualTo(authorId.toString());
        assertThat(eventPayload.get("target_type").asText()).isEqualTo("ANSWER");
        assertThat(eventPayload.get("target_id").asText()).isEqualTo(answerId.toString());
        assertThat(eventPayload.get("action").asText()).isEqualTo("HIDE");
        assertThat(eventPayload.get("reason").asText()).isEqualTo("Contenido ofensivo");
    }

    @Test
    @DisplayName("RESTORE devuelve la respuesta a la vista y avisa al autor")
    void restoreAnswerMakesItVisible() throws Exception {
        setAnswerHidden(true);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Era una broma, no spam", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_id").doesNotExist())
                .andExpect(jsonPath("$.report_status").doesNotExist());

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?",
                Boolean.class, answerId);
        assertThat(hidden).isFalse();

        String action = jdbc.queryForObject("SELECT action FROM moderation_audit_logs", String.class);
        assertThat(action).isEqualTo("RESTORE_CONTENT");

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(1);
        JsonNode event = objectMapper.readTree(jdbc.queryForObject(
                "SELECT payload::text FROM outbox_events", String.class)).get("payload");
        assertThat(event.get("recipient_user_id").asText()).isEqualTo(authorId.toString());
        assertThat(event.get("action").asText()).isEqualTo("RESTORE");
        assertThat(event.get("reason").asText()).isEqualTo("Era una broma, no spam");
    }

    @Test
    @DisplayName("HIDE y RESTORE de una pregunta van y vuelven al estado previo auditado")
    void hideAndRestorePostRestoresPreviousStatus() throws Exception {
        setPostStatus("CLOSED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Fuera de tema", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.hidden").value(true));

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("HIDDEN");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Vuelve a su lugar", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false));

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("CLOSED");

        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT action FROM moderation_audit_logs "
                + "WHERE action = 'HIDE_CONTENT'", String.class)).isEqualTo("HIDE_CONTENT");
    }

    @Test
    @DisplayName("Una pregunta oculta deja de contar en sus tags y vuelve a contar al restaurarla (HU-C6.2-T15)")
    void hiddenPostStopsCountingInItsTagsUntilRestored() throws Exception {
        final UUID tagId = UUID.randomUUID();
        jdbc.update("INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count) "
                + "VALUES (?, ?, 'Java', 'java', ?, 1)", tagId, cohortId, authorId);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, tagId);

        moderatePost("HIDE");
        assertThat(usageCount(tagId)).isZero();

        moderatePost("RESTORE");
        assertThat(usageCount(tagId)).isEqualTo(1);

        moderatePost("HIDE");
        // The author no longer opens the hidden post, so deleting it is a 404 and releases nothing.
        mvc.perform(delete("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorId, "STUDENT")))
                .andExpect(status().isNotFound());
        assertThat(usageCount(tagId)).isZero();
        // A teacher deletes it; the tag already stopped counting when it was hidden, so it is not released twice.
        mvc.perform(delete("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "GESTOR")))
                .andExpect(status().isNoContent());
        assertThat(usageCount(tagId)).isZero();
    }

    private void moderatePost(final String action) throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody(action, "Moderacion", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    private int usageCount(final UUID tagId) {
        return jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
    }

    @Test
    @DisplayName("HIDE de una pregunta oculta y publica el evento para su autor")
    void hidePostPublishesEvent() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Spam masivo", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true));

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("HIDDEN");
        String eventType = jdbc.queryForObject("SELECT event_type FROM outbox_events", String.class);
        assertThat(eventType).isEqualTo("COMMUNITY_CONTENT_MODERATED");
    }

    @Test
    @DisplayName("HIDE y RESTORE de un comentario alternan el flag is_hidden")
    void hideAndRestoreComment() throws Exception {
        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Comentario ofensivo", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("COMMENT"))
                .andExpect(jsonPath("$.hidden").value(true));

        assertThat(jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?",
                Boolean.class, commentId)).isTrue();

        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Se equivoco de canal", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false));

        assertThat(jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?",
                Boolean.class, commentId)).isFalse();
        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(2);
    }

    @Test
    @DisplayName("Un docente de la cohorte puede ocultar contenido")
    void professorCanHideContent() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));

        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Fuera de tema", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true));

        String systemRole = jdbc.queryForObject("SELECT moderator_system_role FROM moderation_audit_logs",
                String.class);
        assertThat(systemRole).isEqualTo("PROFESSOR");
        Boolean delegation = jdbc.queryForObject("SELECT is_cohort_moderator_delegation "
                + "FROM moderation_audit_logs", Boolean.class);
        assertThat(delegation).isFalse();
    }

    @Test
    @DisplayName("Un alumno sin cargo de moderador recibe 403 y no cambia el contenido")
    void plainStudentCannotHideContent() throws Exception {
        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "no me gusta", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?",
                Boolean.class, answerId);
        assertThat(hidden).isFalse();
        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isZero();
    }

    @Test
    @DisplayName("Una comunidad de solo lectura responde 409 community-read-only")
    void readOnlyCommunityBlocksHiding() throws Exception {
        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Spam", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("OPEN");
    }

    @Test
    @DisplayName("Ocultar contenido ya oculto responde 409 conflict")
    void hidingHiddenContentConflicts() throws Exception {
        setAnswerHidden(true);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "duplicado", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Restaurar contenido visible responde 409 conflict")
    void restoringVisibleContentConflicts() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "por las dudas", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Una accion sin reason responde 422 validation-failed")
    void moderationWithoutReasonFails() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("OPEN");
    }

    @Test
    @DisplayName("DUPLICATE enlaza la pregunta a la original, audita MARK_DUPLICATE, cierra el reporte y publica el evento")
    void duplicateLinksQuestionAuditsResolvesReportAndPublishes() throws Exception {
        UUID canonicalId = insertQuestion(cohortId, "Pregunta original", "OPEN");
        UUID reportId = insertReport("POST", postId);

        markDuplicate(postId, duplicateBody(canonicalId, reportId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.action").value("DUPLICATE"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        Map<String, Object> row = jdbc.queryForMap("SELECT status, canonical_post_id FROM posts WHERE id = ?", postId);
        assertThat(row.get("status")).isEqualTo("DUPLICATE");
        assertThat(row.get("canonical_post_id").toString()).isEqualTo(canonicalId.toString());
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("RESOLVED");

        Map<String, Object> audit = jdbc.queryForMap("SELECT action, target_type, reason, details "
                + "FROM moderation_audit_logs");
        assertThat(audit.get("action")).isEqualTo("MARK_DUPLICATE");
        assertThat(audit.get("target_type")).isEqualTo("POST");
        assertThat(audit.get("reason")).isEqualTo("Ya fue respondida");
        JsonNode details = objectMapper.readTree(String.valueOf(audit.get("details")));
        assertThat(details.get("before").get("status").asText()).isEqualTo("OPEN");
        assertThat(details.get("after").get("status").asText()).isEqualTo("DUPLICATE");
        assertThat(details.get("after").get("canonical_post_id").asText()).isEqualTo(canonicalId.toString());

        Map<String, Object> outbox = jdbc.queryForMap("SELECT event_type, payload FROM outbox_events WHERE event_type = 'COMMUNITY_CONTENT_MODERATED'");
        assertThat(outbox.get("event_type")).isEqualTo("COMMUNITY_CONTENT_MODERATED");
        JsonNode eventPayload = objectMapper.readTree(String.valueOf(outbox.get("payload"))).get("payload");
        assertThat(eventPayload.get("recipient_user_id").asText()).isEqualTo(authorId.toString());
        assertThat(eventPayload.get("target_id").asText()).isEqualTo(postId.toString());
        assertThat(eventPayload.get("action").asText()).isEqualTo("DUPLICATE");

        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"))
                .andExpect(jsonPath("$.canonical_post_id").value(canonicalId.toString()))
                .andExpect(jsonPath("$.canonical_post.id").value(canonicalId.toString()))
                .andExpect(jsonPath("$.canonical_post.title").value("Pregunta original"));
    }

    @Test
    @DisplayName("El hilo de una pregunta que no es duplicada trae canonical_post null")
    void regularThreadHasNullCanonicalPost() throws Exception {
        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canonical_post").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    @DisplayName("DUPLICATE sin canonical_post_id responde 422 validation-failed")
    void duplicateWithoutCanonicalIsInvalid() throws Exception {
        markDuplicate(postId, duplicateBody(null, null))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        assertPostUntouched();
    }

    @Test
    @DisplayName("DUPLICATE con una original inexistente responde 404 not-found")
    void duplicateWithUnknownCanonicalIsNotFound() throws Exception {
        markDuplicate(postId, duplicateBody(UUID.randomUUID(), null))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        assertPostUntouched();
    }

    @Test
    @DisplayName("DUPLICATE con una original de otra cohorte, la misma pregunta o ya duplicada responde 422")
    void duplicateWithInvalidCanonicalIsRejected() throws Exception {
        UUID foreign = insertQuestion(UUID.randomUUID(), "Ajena", "OPEN");
        UUID chained = insertQuestion(cohortId, "Ya duplicada", "DUPLICATE");

        for (UUID canonicalId : new UUID[] {foreign, postId, chained}) {
            markDuplicate(postId, duplicateBody(canonicalId, null))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        }

        assertPostUntouched();
    }

    @Test
    @DisplayName("DUPLICATE sobre una respuesta o un comentario responde 422")
    void duplicateOnAnswerOrCommentIsRejected() throws Exception {
        UUID canonicalId = insertQuestion(cohortId, "Original", "OPEN");

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateBody(canonicalId, null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateBody(canonicalId, null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent());

        assertPostUntouched();
    }

    @Test
    @DisplayName("DUPLICATE sin permiso responde 403 y en comunidad de solo lectura 409")
    void duplicateRequiresPermissionAndWritableCommunity() throws Exception {
        UUID canonicalId = insertQuestion(cohortId, "Original", "OPEN");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateBody(canonicalId, null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);

        markDuplicate(postId, duplicateBody(canonicalId, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));

        assertPostUntouched();
    }

    @Test
    @DisplayName("DUPLICATE sobre una pregunta oculta o ya duplicada responde 409 conflict")
    void duplicateOfHiddenOrDuplicatedQuestionConflicts() throws Exception {
        UUID canonicalId = insertQuestion(cohortId, "Original", "OPEN");

        for (String status : new String[] {"HIDDEN", "DUPLICATE"}) {
            setPostStatus(status);
            markDuplicate(postId, duplicateBody(canonicalId, null))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
        }
    }

    @Test
    @DisplayName("Moderar contenido inexistente responde 404 not-found")
    void moderatingUnknownContentIsNotFound() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", UUID.randomUUID())
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "spam", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("Un reporte que no apunta al contenido moderado responde 422 y no cambia nada")
    void mismatchedReportFailsAndRollsBack() throws Exception {
        UUID reportId = insertReport("POST", postId);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "spam", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?",
                Boolean.class, answerId);
        assertThat(hidden).isFalse();
        String reportStatus = jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?",
                String.class, reportId);
        assertThat(reportStatus).isEqualTo("PENDING");
        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isZero();
    }

    @Test
    @DisplayName("Un reporte de otra cohorte responde 404 not-found")
    void reportFromAnotherCohortIsNotFound() throws Exception {
        UUID foreignCohortId = UUID.randomUUID();
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), foreignCohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Otra cohorte", "ACTIVE"));
        UUID foreignReport = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'ANSWER', ?, ?, 'SPAM', 'PENDING', ?)",
                foreignReport, foreignCohortId, answerId, reporterId, Timestamp.from(Instant.now()));

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "spam", foreignReport))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?",
                Boolean.class, answerId);
        assertThat(hidden).isFalse();
    }

    @Test
    @DisplayName("Moderar sin identidad de gateway responde 401")
    void moderationWithoutIdentityIsUnauthorized() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "spam", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("RESTORE con report_id desestima el reporte vinculado")
    void restoreWithReportDismissesIt() throws Exception {
        setAnswerHidden(true);
        UUID reportId = insertReport("ANSWER", answerId);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Era una broma, no spam", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_id").value(reportId.toString()))
                .andExpect(jsonPath("$.report_status").value("DISMISSED"));

        Map<String, Object> report = jdbc.queryForMap(
                "SELECT status, reviewed_by_user_id, resolution_notes FROM content_reports WHERE id = ?", reportId);
        assertThat(report.get("status")).isEqualTo("DISMISSED");
        assertThat(report.get("reviewed_by_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(report.get("resolution_notes")).isEqualTo("Era una broma, no spam");

        String action = jdbc.queryForObject("SELECT action FROM moderation_audit_logs", String.class);
        assertThat(action).isEqualTo("RESTORE_CONTENT");
        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'COMMUNITY_CONTENT_MODERATED'", Integer.class);
        assertThat(outboxCount).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'COMMUNITY_REPORT_REVIEWED'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("HIDE con report_id resuelve con la misma decision los demas reportes PENDING del mismo contenido")
    void hideClosesTheOtherPendingReportsOfTheSameContent() throws Exception {
        UUID linked = insertReport("ANSWER", answerId);
        UUID sameContent = insertReportFrom(UUID.randomUUID(), "ANSWER", answerId, "PENDING");
        UUID alreadyReviewed = insertReportFrom(UUID.randomUUID(), "ANSWER", answerId, "DISMISSED");
        UUID otherContent = insertReportFrom(UUID.randomUUID(), "COMMENT", commentId, "PENDING");

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Contenido ofensivo", linked))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        Map<String, Object> closed = reportRow(sameContent);
        assertThat(closed.get("status")).isEqualTo("RESOLVED");
        assertThat(closed.get("reviewed_by_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(closed.get("resolution_notes")).isEqualTo("Contenido ofensivo");
        assertThat(closed.get("reviewed_at")).isEqualTo(reportRow(linked).get("reviewed_at"));

        Map<String, Object> untouched = reportRow(alreadyReviewed);
        assertThat(untouched.get("status")).isEqualTo("DISMISSED");
        assertThat(untouched.get("reviewed_by_user_id")).isNull();
        assertThat(untouched.get("resolution_notes")).isNull();
        assertThat(reportRow(otherContent).get("status")).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("RESTORE desde un reporte ya cerrado no lo reescribe pero desestima los PENDING del contenido")
    void restoreFromAClosedReportDismissesThePendingOnes() throws Exception {
        setAnswerHidden(true);
        UUID closedReport = insertReportFrom(UUID.randomUUID(), "ANSWER", answerId, "RESOLVED");
        UUID pending = insertReportFrom(UUID.randomUUID(), "ANSWER", answerId, "PENDING");

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Era una broma, no spam", closedReport))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false));

        Map<String, Object> linked = reportRow(closedReport);
        assertThat(linked.get("status")).isEqualTo("RESOLVED");
        assertThat(linked.get("resolution_notes")).isNull();
        Map<String, Object> dismissed = reportRow(pending);
        assertThat(dismissed.get("status")).isEqualTo("DISMISSED");
        assertThat(dismissed.get("resolution_notes")).isEqualTo("Era una broma, no spam");
        assertThat(dismissed.get("reviewed_by_user_id").toString()).isEqualTo(studentModeratorId.toString());
    }

    @Test
    @DisplayName("Ocultar contenido propio audita pero no publica evento de notificacion")
    void hidingOwnContentDoesNotPublishEvent() throws Exception {
        UUID ownCommentId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                ownCommentId, cohortId, postId, studentModeratorId, "Comentario del moderador");

        mvc.perform(post("/api/community/comments/{commentId}/moderation", ownCommentId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "lo pienso mejor", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?",
                Boolean.class, ownCommentId);
        assertThat(hidden).isTrue();
        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isEqualTo(1);
        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isZero();
    }

    @Test
    @DisplayName("Ocultar un comentario de una publicacion borrada responde 404")
    void hidingCommentOfDeletedPostIsNotFound() throws Exception {
        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);

        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "spam", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Boolean hidden = jdbc.queryForObject("SELECT is_hidden FROM post_comments WHERE id = ?",
                Boolean.class, commentId);
        assertThat(hidden).isFalse();
        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isZero();
    }

    @Test
    @DisplayName("FEATURE de una pregunta alterna a destacada, audita, resuelve reporte y no publica outbox")
    void featurePostTogglesFalseToTrue() throws Exception {
        UUID reportId = insertReport("POST", postId);

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Pregunta de referencia", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(postId.toString()))
                .andExpect(jsonPath("$.action").value("FEATURE"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_id").value(reportId.toString()))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        Boolean featured = jdbc.queryForObject("SELECT is_featured FROM posts WHERE id = ?",
                Boolean.class, postId);
        assertThat(featured).isTrue();

        Map<String, Object> report = jdbc.queryForMap(
                "SELECT status, reviewed_by_user_id, resolution_notes FROM content_reports WHERE id = ?", reportId);
        assertThat(report.get("status")).isEqualTo("RESOLVED");
        assertThat(report.get("reviewed_by_user_id").toString()).isEqualTo(adminId.toString());
        assertThat(report.get("resolution_notes")).isEqualTo("Pregunta de referencia");

        Map<String, Object> audit = jdbc.queryForMap("SELECT moderator_user_id, moderator_system_role, "
                + "is_cohort_moderator_delegation, action, target_type, reason, details "
                + "FROM moderation_audit_logs WHERE action = 'FEATURE_POST'");
        assertThat(audit.get("moderator_user_id").toString()).isEqualTo(adminId.toString());
        assertThat(audit.get("moderator_system_role")).isEqualTo("ADMIN");
        assertThat(audit.get("is_cohort_moderator_delegation")).isEqualTo(Boolean.FALSE);
        assertThat(audit.get("action")).isEqualTo("FEATURE_POST");
        assertThat(audit.get("target_type")).isEqualTo("POST");
        assertThat(audit.get("reason")).isEqualTo("Pregunta de referencia");

        JsonNode details = objectMapper.readTree(String.valueOf(audit.get("details")));
        assertThat(details.get("before").get("is_featured").asBoolean()).isFalse();
        assertThat(details.get("after").get("is_featured").asBoolean()).isTrue();

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'COMMUNITY_CONTENT_MODERATED'", Integer.class);
        assertThat(outboxCount).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'COMMUNITY_REPORT_REVIEWED'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("FEATURE de una pregunta destacada quita el destacado y audita")
    void featurePostTogglesTrueToFalse() throws Exception {
        jdbc.update("UPDATE posts SET is_featured = true WHERE id = ?", postId);

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Ya no es prioritaria", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(postId.toString()))
                .andExpect(jsonPath("$.action").value("FEATURE"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_id").doesNotExist())
                .andExpect(jsonPath("$.report_status").doesNotExist());

        Boolean featured = jdbc.queryForObject("SELECT is_featured FROM posts WHERE id = ?",
                Boolean.class, postId);
        assertThat(featured).isFalse();

        Map<String, Object> audit = jdbc.queryForMap("SELECT action, details FROM moderation_audit_logs "
                + "WHERE action = 'FEATURE_POST'");
        assertThat(audit.get("action")).isEqualTo("FEATURE_POST");

        JsonNode details = objectMapper.readTree(String.valueOf(audit.get("details")));
        assertThat(details.get("before").get("is_featured").asBoolean()).isTrue();
        assertThat(details.get("after").get("is_featured").asBoolean()).isFalse();

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isZero();
    }

    @Test
    @DisplayName("Un alumno moderador recibe 403 al intentar destacar una pregunta")
    void studentModeratorCannotFeaturePost() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        Boolean featured = jdbc.queryForObject("SELECT is_featured FROM posts WHERE id = ?",
                Boolean.class, postId);
        assertThat(featured).isFalse();
        Integer auditCount = jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs", Integer.class);
        assertThat(auditCount).isZero();
    }

    @Test
    @DisplayName("Comunidad de solo lectura responde 409 community-read-only al intentar destacar")
    void readOnlyCommunityBlocksFeaturing() throws Exception {
        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));

        Boolean featured = jdbc.queryForObject("SELECT is_featured FROM posts WHERE id = ?",
                Boolean.class, postId);
        assertThat(featured).isFalse();
    }

    @Test
    @DisplayName("Destacar una publicacion oculta responde 409 conflict")
    void hiddenPostCannotBeFeatured() throws Exception {
        setPostStatus("HIDDEN");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"))
                .andExpect(jsonPath("$.detail").value("No se puede destacar una publicacion oculta"));

        Boolean featured = jdbc.queryForObject("SELECT is_featured FROM posts WHERE id = ?",
                Boolean.class, postId);
        assertThat(featured).isFalse();
    }

    @Test
    @DisplayName("FEATURE sobre respuesta o comentario responde 422 validation-failed")
    void featureOnAnswerOrCommentFailsValidation() throws Exception {
        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.detail").value("FEATURE solo aplica a preguntas"));

        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.detail").value("FEATURE solo aplica a preguntas"));
    }

    @Test
    @DisplayName("Un alumno moderador cierra y reabre una pregunta y se avisa al autor")
    void studentModeratorClosesAndReopensAPost() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("CLOSE", "Ya esta resuelta", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("CLOSE"))
                .andExpect(jsonPath("$.hidden").value(false));
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("CLOSED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("REOPEN", "Hay una duda nueva", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("OPEN");

        assertThat(jdbc.queryForList("SELECT action FROM moderation_audit_logs ORDER BY created_at, action",
                String.class)).containsExactlyInAnyOrder("CLOSE_POST", "REOPEN_POST");
        assertThat(jdbc.queryForObject("SELECT is_cohort_moderator_delegation FROM moderation_audit_logs "
                + "WHERE action = 'CLOSE_POST'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT payload->'payload'->>'action' FROM outbox_events", String.class))
                .containsExactlyInAnyOrder("CLOSE", "REOPEN");
    }

    @Test
    @DisplayName("Reabrir sin motivo es valido y la auditoria guarda el motivo generico")
    void reopenWithoutReasonRecordsTheGenericReason() throws Exception {
        setPostStatus("CLOSED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"REOPEN\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT reason FROM moderation_audit_logs WHERE action = 'REOPEN_POST'",
                String.class)).isEqualTo(ModerationActionRequest.NO_REASON);
    }

    @Test
    @DisplayName("Solo el staff bloquea; desbloquear devuelve la pregunta al estado previo al bloqueo")
    void lockIsStaffOnlyAndUnlockRestoresThePreviousStatus() throws Exception {
        setPostStatus("CLOSED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("LOCK", "Discusion subida de tono", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("CLOSED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("LOCK", "Discusion subida de tono", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("LOCKED");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("UNLOCK", "Ya se calmaron los animos", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("CLOSED");
    }

    @Test
    @DisplayName("Destacar una publicacion inexistente responde 404 not-found")
    void featuringUnknownPostIsNotFound() throws Exception {
        UUID unknownId = UUID.randomUUID();

        mvc.perform(post("/api/community/posts/{postId}/moderation", unknownId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("FEATURE", "Destacada", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }
}
