package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Rechazar un reporte (PATCH /reports/{reportId} con DISMISSED) deja una sola fila DISMISS_REPORT en
 * GET /cohorts/{cohortId}/moderation-audit, y un rechazo que no se concreta no deja ninguna.
 */
class DismissedReportAuditEndpointIT extends AbstractIntegrationTest {

    private static final String NOTES = "El contenido no incumple las reglas";
    private static final String AUDIT_PATH = "/api/community/cohorts/{cohortId}/moderation-audit";
    private static final String REPORT_PATH = "/api/community/reports/{reportId}";
    private static final String DISMISS_BODY = "{\"status\":\"DISMISSED\",\"resolution_notes\":\"" + NOTES + "\"}";

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID reporterId;
    private UUID authorId;
    private UUID studentModeratorId;
    private UUID studentId;
    private UUID professorId;
    private UUID adminId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        postId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, professorId)).thenReturn(Optional.of("PROFESSOR"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, professorId, "Cohort", "ACTIVE"));
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta reportada", "Contenido de la pregunta reportada");
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, studentModeratorId, professorId);
    }

    private UUID insertReport(final UUID reporter, final String status) {
        final UUID reportId = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'POST', ?, ?, 'SPAM', ?, ?)",
                reportId, cohortId, postId, reporter, status, Timestamp.from(Instant.now()));
        return reportId;
    }

    private void dismiss(final UUID reportId, final UUID moderator, final String role) throws Exception {
        mvc.perform(patch(REPORT_PATH, reportId)
                        .with(IdentityRequests.asUser(moderator, role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DISMISS_BODY)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    private int auditRows(final String action) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM moderation_audit_logs WHERE cohort_id = ? AND action = ?",
                Integer.class, cohortId, action);
    }

    private int auditRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM moderation_audit_logs WHERE cohort_id = ?",
                Integer.class, cohortId);
    }

    @Test
    @DisplayName("Rechazar un reporte deja una fila DISMISS_REPORT con actor, rol, contenido y razon, y el filtro la encuentra")
    void dismissLeavesOneAuditRow() throws Exception {
        final UUID reportId = insertReport(reporterId, "PENDING");

        dismiss(reportId, adminId, "ADMIN");

        mvc.perform(get(AUDIT_PATH, cohortId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].action").value("DISMISS_REPORT"))
                .andExpect(jsonPath("$.items[0].moderator_user_id").value(adminId.toString()))
                .andExpect(jsonPath("$.items[0].moderator_system_role").value("ADMIN"))
                .andExpect(jsonPath("$.items[0].is_cohort_moderator_delegation").value(false))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"))
                .andExpect(jsonPath("$.items[0].target_id").value(postId.toString()))
                .andExpect(jsonPath("$.items[0].reason").value(NOTES))
                .andExpect(jsonPath("$.items[0].details.before.report_id").value(reportId.toString()))
                .andExpect(jsonPath("$.items[0].details.before.status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].details.after.status").value("DISMISSED"))
                .andExpect(jsonPath("$.items[0].created_at").isNotEmpty());

        mvc.perform(get(AUDIT_PATH, cohortId)
                        .param("action", "DISMISS_REPORT")
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].action").value("DISMISS_REPORT"));
        mvc.perform(get(AUDIT_PATH, cohortId)
                        .param("action", "HIDE_CONTENT")
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("Rechazar un reporte que cierra otros pendientes del mismo contenido deja una sola fila")
    void dismissWithOtherPendingReportsLeavesOneRow() throws Exception {
        final UUID decided = insertReport(reporterId, "PENDING");
        final UUID other = insertReport(UUID.randomUUID(), "PENDING");

        dismiss(decided, adminId, "ADMIN");

        assertThat(auditRows("DISMISS_REPORT")).isEqualTo(1);
        assertThat(auditRows()).isEqualTo(1);
        final String details = jdbc.queryForObject(
                "SELECT details::text FROM moderation_audit_logs WHERE cohort_id = ?", String.class, cohortId);
        assertThat(details).contains(other.toString());
    }

    @Test
    @DisplayName("Un alumno moderador que rechaza queda como STUDENT con is_cohort_moderator_delegation true")
    void studentModeratorDismissIsADelegation() throws Exception {
        final UUID reportId = insertReport(reporterId, "PENDING");

        dismiss(reportId, studentModeratorId, "STUDENT");

        mvc.perform(get(AUDIT_PATH, cohortId)
                        .param("action", "DISMISS_REPORT")
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].moderator_user_id").value(studentModeratorId.toString()))
                .andExpect(jsonPath("$.items[0].moderator_system_role").value("STUDENT"))
                .andExpect(jsonPath("$.items[0].is_cohort_moderator_delegation").value(true));
    }

    @Test
    @DisplayName("Un rechazo que responde 409, 403, 404 o solo lectura no deja fila")
    void dismissThatDoesNotHappenLeavesNoRow() throws Exception {
        final UUID resolved = insertReport(reporterId, "RESOLVED");
        final UUID pending = insertReport(UUID.randomUUID(), "PENDING");

        mvc.perform(patch(REPORT_PATH, resolved)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(DISMISS_BODY))
                .andExpect(status().isConflict());
        mvc.perform(patch(REPORT_PATH, pending)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(DISMISS_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(patch(REPORT_PATH, UUID.randomUUID())
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(DISMISS_BODY))
                .andExpect(status().isNotFound());
        final CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);
        mvc.perform(patch(REPORT_PATH, pending)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(DISMISS_BODY))
                .andExpect(status().isConflict());

        assertThat(auditRows()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, pending))
                .isEqualTo("PENDING");
    }
}
