package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasLength;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration test with a PostgreSQL 16 container for the moderation tray:
 * GET /api/community/cohorts/{cohortId}/reports and
 * PATCH /api/community/reports/{reportId}.
 */
class ReportTrayEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID reporterId;
    private UUID authorId;
    private UUID studentModeratorId;
    private UUID studentId;
    private UUID adminId;
    private UUID professorId;
    private UUID postId;
    private UUID answerId;
    private UUID commentId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();
        commentId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, professorId, "Cohort", "ACTIVE"));

        UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta reportada", "Contenido de la pregunta reportada");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, authorId, "Respuesta reportada");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, authorId, "Comentario reportado");

        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, studentModeratorId, professorId);
    }

    private UUID insertReport(String targetType, UUID targetId, String status, Instant createdAt) {
        return insertReportBy(reporterId, targetType, targetId, status, createdAt);
    }

    private UUID insertReportBy(UUID reporter, String targetType, UUID targetId, String status, Instant createdAt) {
        UUID reportId = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                reportId, cohortId, targetType, targetId, reporter, "SPAM", status, Timestamp.from(createdAt));
        return reportId;
    }

    private UUID insertReport(String targetType, UUID targetId, String status, Instant createdAt,
                              String reason, String description) {
        UUID reportId = insertReport(targetType, targetId, status, createdAt);
        jdbc.update("UPDATE content_reports SET reason = ?, description = ? WHERE id = ?",
                reason, description, reportId);
        return reportId;
    }

    private void insertAudit(String action, String targetType, UUID targetId, Instant createdAt) {
        jdbc.update("INSERT INTO moderation_audit_logs (cohort_id, moderator_user_id, moderator_system_role, "
                        + "action, target_type, target_id, reason, created_at) VALUES (?, ?, 'STUDENT', ?, ?, ?, ?, ?)",
                cohortId, studentModeratorId, action, targetType, targetId, "motivo", Timestamp.from(createdAt));
    }

    private String resolveBody(String status, String notes) {
        return "{\"status\":\"" + status + "\",\"resolution_notes\":\"" + notes + "\"}";
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports lista los PENDING mas nuevos primero con el resumen del contenido")
    void listPendingReports() throws Exception {
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"));
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-02T10:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].reporter_user_id").value(reporterId.toString()))
                .andExpect(jsonPath("$.items[0].target_author_user_id").value(authorId.toString()))
                .andExpect(jsonPath("$.items[0].target_excerpt").value("Pregunta reportada - Contenido de la pregunta reportada"))
                .andExpect(jsonPath("$.items[1].target_type").value("ANSWER"))
                .andExpect(jsonPath("$.items[1].target_excerpt").value("Respuesta reportada"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports dice si el contenido esta oculto ahora, aunque el reporte siga RESOLVED")
    void listReportsWithTheCurrentHiddenStateOfTheTarget() throws Exception {
        insertReport("POST", postId, "RESOLVED", Instant.parse("2026-01-01T10:00:00Z"));
        insertReport("ANSWER", answerId, "RESOLVED", Instant.parse("2026-01-02T10:00:00Z"));
        insertReport("COMMENT", commentId, "RESOLVED", Instant.parse("2026-01-03T10:00:00Z"));
        // The post and the comment stay hidden; the answer was hidden and then restored.
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);
        jdbc.update("UPDATE post_comments SET is_hidden = TRUE WHERE id = ?", commentId);

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("status", "RESOLVED")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].target_type").value("COMMENT"))
                .andExpect(jsonPath("$.items[0].target_hidden").value(true))
                .andExpect(jsonPath("$.items[1].target_type").value("ANSWER"))
                .andExpect(jsonPath("$.items[1].target_hidden").value(false))
                .andExpect(jsonPath("$.items[2].target_type").value("POST"))
                .andExpect(jsonPath("$.items[2].target_hidden").value(true));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports trae last_modified_at con la ultima accion de moderacion del contenido")
    void listReportsWithTheLastModificationOfTheTarget() throws Exception {
        insertReport("POST", postId, "RESOLVED", Instant.parse("2026-01-01T10:00:00Z"));
        insertReport("ANSWER", answerId, "RESOLVED", Instant.parse("2026-01-02T10:00:00Z"));
        insertReport("COMMENT", commentId, "RESOLVED", Instant.parse("2026-01-03T10:00:00Z"));
        // The post was hidden, restored and hidden again; the comment was hidden once; the answer was never moderated.
        insertAudit("HIDE_CONTENT", "POST", postId, Instant.parse("2026-01-04T09:00:00Z"));
        insertAudit("RESTORE_CONTENT", "POST", postId, Instant.parse("2026-01-05T09:30:00Z"));
        insertAudit("HIDE_CONTENT", "POST", postId, Instant.parse("2026-01-06T11:15:00Z"));
        insertAudit("HIDE_CONTENT", "COMMENT", commentId, Instant.parse("2026-01-04T08:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("status", "RESOLVED")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].target_type").value("COMMENT"))
                .andExpect(jsonPath("$.items[0].last_modified_at").value(startsWith("2026-01-04T08:00:00")))
                .andExpect(jsonPath("$.items[1].target_type").value("ANSWER"))
                .andExpect(jsonPath("$.items[1].last_modified_at").doesNotExist())
                .andExpect(jsonPath("$.items[2].target_type").value("POST"))
                .andExpect(jsonPath("$.items[2].last_modified_at").value(startsWith("2026-01-06T11:15:00")));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports recorta a una linea el extracto de un contenido muy largo")
    void listReportsWithALongContentCutToOneLine() throws Exception {
        jdbc.update("UPDATE posts SET content_markdown = ? WHERE id = ?",
                "primera linea\n\n" + "palabra ".repeat(2000), postId);
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].target_excerpt").value(allOf(
                        hasLength(203), endsWith("..."), not(containsString("\n")))));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports deja target_hidden en null cuando el contenido ya no existe")
    void listReportsWithoutHiddenStateForAMissingTarget() throws Exception {
        insertReport("ANSWER", UUID.randomUUID(), "RESOLVED", Instant.parse("2026-01-01T10:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("status", "RESOLVED")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].target_hidden").doesNotExist());
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?status=RESOLVED filtra por estado")
    void listReportsByStatus() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"));
        insertReport("ANSWER", answerId, "RESOLVED", Instant.parse("2026-01-02T10:00:00Z"));
        insertReport("COMMENT", commentId, "RESOLVED", Instant.parse("2026-01-03T10:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("status", "RESOLVED")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].target_type").value("COMMENT"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports pagina la bandeja")
    void listReportsPaginated() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"));
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-02T10:00:00Z"));
        insertReport("COMMENT", commentId, "PENDING", Instant.parse("2026-01-03T10:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("page", "1")
                        .param("size", "1")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].target_type").value("ANSWER"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?search= filtra por texto y el total refleja lo filtrado")
    void listReportsByText() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"),
                "SPAM", "contenido duplicado de otra pregunta");
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-02T10:00:00Z"),
                "OFFENSIVE", "insulto directo a un companero");
        insertReport("COMMENT", commentId, "PENDING", Instant.parse("2026-01-03T10:00:00Z"),
                "SPAM", "comentario sin aporte");

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("search", "DUPLICADO")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].description").value("contenido duplicado de otra pregunta"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?search= filtra por el motivo del reporte")
    void listReportsByReason() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"),
                "SPAM", "uno");
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-02T10:00:00Z"),
                "OFFENSIVE", "dos");

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("search", "offensive")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].reason").value("OFFENSIVE"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?search= busca por fecha en el formato que muestra la bandeja")
    void listReportsByVisibleDate() throws Exception {
        // 2026-10-20T15:00:00Z is 2026-10-20 12:00 in Buenos Aires.
        insertReport("POST", postId, "PENDING", Instant.parse("2026-10-20T15:00:00Z"));
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-10-19T15:00:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("search", "20/10 12")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"20/1", "/10", "10/2026", "12:", ":00", "20/10 1", "20 de oct", "20/10/2026 12:00"})
    @DisplayName("GET /cohorts/{cohortId}/reports?search= acepta cualquier parte de la fecha y de la hora")
    void listReportsByPartOfTheVisibleDate(final String typed) throws Exception {
        // 2026-10-20T15:00:00Z is 2026-10-20 12:00 in Buenos Aires.
        insertReport("POST", postId, "PENDING", Instant.parse("2026-10-20T15:00:00Z"));
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-03-05T21:30:00Z"));

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("search", typed)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?search= se combina con el estado de la pestana")
    void listReportsByTextAndStatus() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"),
                "SPAM", "texto buscado");
        insertReport("ANSWER", answerId, "RESOLVED", Instant.parse("2026-01-02T10:00:00Z"),
                "SPAM", "texto buscado");

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("status", "RESOLVED")
                        .param("search", "texto buscado")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].target_type").value("ANSWER"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports?search= de un termino corto busca igual")
    void listReportsByShortTerm() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"),
                "SPAM", "ok");
        insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-02T10:00:00Z"),
                "SPAM", "otra cosa");

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .param("search", "ok")
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].description").value("ok"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports responde 403 a un alumno que no modera")
    void listReportsForbiddenForPlainStudent() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports permite a un admin de plataforma sin membresia")
    void listReportsAllowedForAdmin() throws Exception {
        insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports responde 404 cuando la comunidad no existe")
    void listReportsUnknownCohort() throws Exception {
        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", UUID.randomUUID())
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports responde 401 sin identidad de gateway")
    void listReportsWithoutIdentity() throws Exception {
        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} cierra con la misma resolucion los demas reportes PENDING del mismo contenido")
    void resolveReportClosesTheOtherPendingReportsOfTheSameContent() throws Exception {
        UUID decided = insertReport("POST", postId, "PENDING", Instant.parse("2026-01-01T10:00:00Z"));
        // Another reporter: the same reporter cannot have two PENDING reports on one content (uq_content_reports_one_pending).
        UUID sameContent = insertReportBy(UUID.randomUUID(), "POST", postId, "PENDING",
                Instant.parse("2026-01-02T10:00:00Z"));
        UUID alreadyReviewed = insertReport("POST", postId, "DISMISSED", Instant.parse("2026-01-03T10:00:00Z"));
        UUID otherContent = insertReport("ANSWER", answerId, "PENDING", Instant.parse("2026-01-04T10:00:00Z"));

        mvc.perform(patch("/api/community/reports/{reportId}", decided)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("DISMISSED", "no incumple"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));

        var closed = jdbc.queryForMap("SELECT status, reviewed_by_user_id, reviewed_at, resolution_notes "
                + "FROM content_reports WHERE id = ?", sameContent);
        var decidedRow = jdbc.queryForMap("SELECT reviewed_at FROM content_reports WHERE id = ?", decided);
        assertThat(closed.get("status")).isEqualTo("DISMISSED");
        assertThat(closed.get("reviewed_by_user_id")).isEqualTo(studentModeratorId);
        assertThat(closed.get("resolution_notes")).isEqualTo("no incumple");
        assertThat(closed.get("reviewed_at")).isEqualTo(decidedRow.get("reviewed_at"));

        var untouched = jdbc.queryForMap("SELECT status, reviewed_by_user_id, resolution_notes "
                + "FROM content_reports WHERE id = ?", alreadyReviewed);
        assertThat(untouched.get("status")).isEqualTo("DISMISSED");
        assertThat(untouched.get("reviewed_by_user_id")).isNull();
        assertThat(untouched.get("resolution_notes")).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, otherContent))
                .isEqualTo("PENDING");

        mvc.perform(get("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].target_type").value("ANSWER"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} resuelve el reporte y sella moderador, fecha y notas")
    void resolveReportAsModerator() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("RESOLVED", "spam confirmado"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.reviewed_by_user_id").value(studentModeratorId.toString()))
                .andExpect(jsonPath("$.reviewed_at").isNotEmpty())
                .andExpect(jsonPath("$.resolution_notes").value("spam confirmado"));

        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("SELECT reviewed_by_user_id FROM content_reports WHERE id = ?",
                UUID.class, reportId)).isEqualTo(studentModeratorId);
        assertThat(jdbc.queryForObject("SELECT resolution_notes FROM content_reports WHERE id = ?",
                String.class, reportId)).isEqualTo("spam confirmado");
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} permite desestimar como DISMISSED")
    void dismissReportAsModerator() throws Exception {
        UUID reportId = insertReport("ANSWER", answerId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("DISMISSED", "no corresponde"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));

        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("DISMISSED");
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 403 a un alumno que no modera")
    void resolveReportForbiddenForPlainStudent() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("RESOLVED", "nota")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("PENDING");
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 409 cuando el reporte ya fue resuelto")
    void resolveReportAlreadyResolved() throws Exception {
        UUID reportId = insertReport("POST", postId, "RESOLVED", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("DISMISSED", "nota")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 404 cuando el reporte no existe")
    void resolveUnknownReport() throws Exception {
        mvc.perform(patch("/api/community/reports/{reportId}", UUID.randomUUID())
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("RESOLVED", "nota")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 422 cuando el status pedido es PENDING")
    void resolveReportWithPendingStatus() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("PENDING", "nota")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("PENDING");
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 422 sin resolution_notes")
    void resolveReportWithoutNotes() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"resolution_notes\":\"   \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("resolution_notes"));

        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("PENDING");
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 409 community-read-only en comunidad de solo lectura")
    void resolveReportWhenCommunityReadOnly() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());
        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("RESOLVED", "nota")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 401 sin identidad de gateway")
    void resolveReportWithoutIdentity() throws Exception {
        UUID reportId = insertReport("POST", postId, "PENDING", Instant.now());

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resolveBody("RESOLVED", "nota")))
                .andExpect(status().isUnauthorized());
    }
}
