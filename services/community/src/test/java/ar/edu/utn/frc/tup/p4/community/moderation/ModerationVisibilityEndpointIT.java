package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * End-to-end HU-C6.2 test with a PostgreSQL 16 container: report a post, hide it
 * with report_id, a plain student stops seeing it in the feed and in the thread,
 * the audit keeps the moderator delegation, the linked report is resolved and the
 * outbox carries the notification; restore brings it back. Also covers a hidden
 * answer and a hidden comment: masked for students, visible to teachers.
 */
class ModerationVisibilityEndpointIT extends AbstractIntegrationTest {

    private static final String POST_TITLE = "Pregunta reportada";
    private static final String ANSWER_TEXT = "Respuesta reportada";
    private static final String COMMENT_TEXT = "Comentario reportado";

    @Autowired
    private ObjectMapper objectMapper;

    private final UUID studentId = UUID.randomUUID();
    private final UUID studentModeratorId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();

    private UUID cohortId;
    private UUID postId;
    private UUID answerId;
    private UUID commentId;

    @BeforeEach
    void seedReportedContent() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();
        commentId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Moderation visibility", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", teacherId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, POST_TITLE, "Contenido de la pregunta");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, authorId, ANSWER_TEXT);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, authorId, COMMENT_TEXT);
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, studentModeratorId, teacherId);
        jdbc.update("DELETE FROM outbox_events");
    }

    @Test
    @DisplayName("Reportar, ocultar con report_id, quitarlo al alumno, auditar y restaurar (E2E)")
    void reportHideAndRestoreKeepsThePostAwayFromStudents() throws Exception {
        assertThat(feedTitles(asStudent(studentId))).containsExactly(POST_TITLE);
        mvc.perform(get(threadPath()).with(asStudent(studentId))).andExpect(status().isOk());

        final UUID reportId = createReport("POST", postId);

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(asStudent(studentModeratorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Spam reiterado", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.action").value("HIDE"))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.report_id").value(reportId.toString()))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        assertThat(feedTitles(asStudent(studentId))).doesNotContain(POST_TITLE);
        mvc.perform(get(threadPath()).with(asStudent(studentId)))
                .andExpect(status().isNotFound());

        final Map<String, Object> audit = jdbc.queryForMap("SELECT moderator_user_id, moderator_system_role, "
                + "is_cohort_moderator_delegation, action, target_type, reason FROM moderation_audit_logs");
        assertThat(audit.get("moderator_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(audit.get("moderator_system_role")).isEqualTo("STUDENT");
        assertThat(audit.get("is_cohort_moderator_delegation")).isEqualTo(Boolean.TRUE);
        assertThat(audit.get("action")).isEqualTo("HIDE_CONTENT");
        assertThat(audit.get("target_type")).isEqualTo("POST");
        assertThat(audit.get("reason")).isEqualTo("Spam reiterado");

        final Map<String, Object> report = jdbc.queryForMap("SELECT status, reviewed_by_user_id, "
                + "resolution_notes FROM content_reports WHERE id = ?", reportId);
        assertThat(report.get("status")).isEqualTo("RESOLVED");
        assertThat(report.get("reviewed_by_user_id").toString()).isEqualTo(studentModeratorId.toString());
        assertThat(report.get("resolution_notes")).isEqualTo("Spam reiterado");

        final Map<String, Object> outbox = jdbc.queryForMap("SELECT topic, event_type, payload "
                + "FROM outbox_events WHERE event_type = 'COMMUNITY_CONTENT_MODERATED'");
        assertThat(outbox.get("topic")).isEqualTo("community.events");
        assertThat(outbox.get("event_type")).isEqualTo("COMMUNITY_CONTENT_MODERATED");
        final JsonNode payload = objectMapper.readTree(String.valueOf(outbox.get("payload"))).get("payload");
        assertThat(payload.get("recipient_user_id").asText()).isEqualTo(authorId.toString());
        assertThat(payload.get("target_type").asText()).isEqualTo("POST");
        assertThat(payload.get("action").asText()).isEqualTo("HIDE");

        mvc.perform(post("/api/community/posts/{postId}/moderation", postId)
                        .with(asStudent(studentModeratorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("RESTORE", "Falsa alarma", null))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false));

        assertThat(feedTitles(asStudent(studentId))).containsExactly(POST_TITLE);
        mvc.perform(get(threadPath()).with(asStudent(studentId))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Una respuesta oculta se enmascara para el alumno y se ve para el docente")
    void hiddenAnswerIsMaskedForStudentsAndVisibleToTeachers() throws Exception {
        mvc.perform(get(threadPath()).with(asStudent(studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].content_markdown").value(ANSWER_TEXT));

        final UUID reportId = createReport("ANSWER", answerId);

        mvc.perform(post("/api/community/answers/{answerId}/moderation", answerId)
                        .with(asStudent(studentModeratorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Respuesta ofensiva", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        mvc.perform(get(threadPath()).with(asStudent(studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].is_hidden").value(true))
                .andExpect(jsonPath("$.answers[0].content_markdown").doesNotExist());

        mvc.perform(get(threadPath()).with(IdentityRequests.asUser(teacherId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].is_hidden").value(true))
                .andExpect(jsonPath("$.answers[0].content_markdown").value(ANSWER_TEXT));
    }

    @Test
    @DisplayName("Un comentario oculto se enmascara para el alumno y se ve para el docente")
    void hiddenCommentIsMaskedForStudentsAndVisibleToTeachers() throws Exception {
        mvc.perform(get(threadPath()).with(asStudent(studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comments[0].content_text").value(COMMENT_TEXT));

        final UUID reportId = createReport("COMMENT", commentId);

        mvc.perform(post("/api/community/comments/{commentId}/moderation", commentId)
                        .with(asStudent(studentModeratorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(moderationBody("HIDE", "Comentario ofensivo", reportId))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        mvc.perform(get(threadPath()).with(asStudent(studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comments[0].is_hidden").value(true))
                .andExpect(jsonPath("$.comments[0].content_text").doesNotExist());

        mvc.perform(get(threadPath()).with(IdentityRequests.asUser(teacherId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comments[0].is_hidden").value(true))
                .andExpect(jsonPath("$.comments[0].content_text").value(COMMENT_TEXT));
    }

    private UUID createReport(final String targetType, final UUID targetId) throws Exception {
        final String body = mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(asStudent(studentId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"" + targetType + "\",\"target_id\":\"" + targetId
                                + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(body).get("id").asText());
    }

    private String moderationBody(final String action, final String reason, final UUID reportId) {
        final String reportPart = reportId == null ? "" : ",\"report_id\":\"" + reportId + "\"";
        return "{\"action\":\"" + action + "\",\"reason\":\"" + reason + "\"" + reportPart + "}";
    }

    private List<String> feedTitles(final RequestPostProcessor identity) throws Exception {
        final String body = mvc.perform(get("/api/community/cohorts/{cohortId}/posts", cohortId).with(identity))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.items[*].title");
    }

    private String threadPath() {
        return "/api/community/posts/" + postId;
    }

    private static RequestPostProcessor asStudent(final UUID userId) {
        return IdentityRequests.asUser(userId, "STUDENT");
    }
}
