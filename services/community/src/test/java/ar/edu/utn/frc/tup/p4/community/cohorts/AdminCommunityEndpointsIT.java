package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * Integration and security tests for admin community management endpoints.
 */
class AdminCommunityEndpointsIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community/admin/communities";

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId1;
    private UUID cohortId2;
    private UUID adminUserId;
    private UUID studentUserId;
    private UUID professorUserId;
    private UUID gestorUserId;

    @BeforeEach
    void setUp() {
        cohortId1 = UUID.randomUUID();
        cohortId2 = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();
        professorUserId = UUID.randomUUID();
        gestorUserId = UUID.randomUUID();

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId1, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Backend 1", "ACTIVE"
        ));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId2, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Frontend 2", "READ_ONLY"
        ));

        when(courseClient.getCohortColor(any(), any())).thenReturn(Optional.of("#336699"));
    }

    @Test
    @DisplayName("Unauthenticated caller receives 401 Unauthorized")
    void unauthenticatedReceives401() throws Exception {
        mvc.perform(get(BASE))
                .andExpect(status().isUnauthorized());

        mvc.perform(get(BASE + "/{cohortId}", cohortId1))
                .andExpect(status().isUnauthorized());

        mvc.perform(patch(BASE + "/{cohortId}/status", cohortId1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"READ_ONLY\", \"reason\": \"Fin de ciclo\"}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post(BASE + "/{cohortId}/reprovision", cohortId1))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Non-admin roles receive 403 Forbidden")
    void nonAdminReceives403() throws Exception {
        // STUDENT
        mvc.perform(get(BASE).with(IdentityRequests.asUser(studentUserId, "STUDENT")))
                .andExpect(status().isForbidden());

        // PROFESSOR
        mvc.perform(get(BASE + "/{cohortId}", cohortId1).with(IdentityRequests.asUser(professorUserId, "PROFESSOR")))
                .andExpect(status().isForbidden());

        // GESTOR without ADMIN
        mvc.perform(patch(BASE + "/{cohortId}/status", cohortId1)
                        .with(IdentityRequests.asUser(gestorUserId, "GESTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"READ_ONLY\", \"reason\": \"Intento no autorizado\"}"))
                .andExpect(status().isForbidden());

        // Reprovision as STUDENT
        mvc.perform(post(BASE + "/{cohortId}/reprovision", cohortId1)
                        .with(IdentityRequests.asUser(studentUserId, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Admin lists communities with pagination, filters and aggregated counters")
    void adminListsCommunitiesWithCounters() throws Exception {
        // Insert forum and posts for cohort 1
        final UUID forumId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        final Instant recent = Instant.now().minus(2, ChronoUnit.HOURS);

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId1, "Foro General", authorId);

        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Duda', 'Contenido', 'QUESTION', 'OPEN', false, ?)",
                postId, cohortId1, forumId, authorId, Timestamp.from(recent));

        // Insert pending report
        jdbc.update("INSERT INTO content_reports (id, cohort_id, reporter_user_id, target_type, target_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, 'POST', ?, 'SPAM', 'PENDING', ?)",
                UUID.randomUUID(), cohortId1, UUID.randomUUID(), postId, Timestamp.from(recent));

        mvc.perform(get(BASE)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .param("page", "0")
                        .param("size", "10")
                        .param("sort", "NAME")
                        .param("direction", "ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].cohort_id").value(cohortId1.toString()))
                .andExpect(jsonPath("$.items[0].posts_count").value(1))
                .andExpect(jsonPath("$.items[0].questions_count").value(1))
                .andExpect(jsonPath("$.items[0].questions_unanswered_count").value(1))
                .andExpect(jsonPath("$.items[0].open_reports_count").value(1))
                .andExpect(jsonPath("$.items[0].active_participants_7d").value(1))
                .andExpect(jsonPath("$.items[1].cohort_id").value(cohortId2.toString()))
                .andExpect(jsonPath("$.items[1].posts_count").value(0));
    }

    @Test
    @DisplayName("Admin gets full community detail and activity metrics")
    void adminGetsCommunityDetail() throws Exception {
        mvc.perform(get(BASE + "/{cohortId}", cohortId1)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId1.toString()))
                .andExpect(jsonPath("$.name").value("Comunidad Backend 1"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.cohort_color").value("#336699"))
                .andExpect(jsonPath("$.posts_count").value(0));
    }

    @Test
    @DisplayName("Admin archives and reactivates community with moderation audit trail")
    void adminArchivesAndReactivatesCommunityWithAudit() throws Exception {
        // 1. Archive community
        final String archiveBody = """
                {
                    "status": "READ_ONLY",
                    "reason": "Cierre preventivo por moderacion"
                }
                """;

        mvc.perform(patch(BASE + "/{cohortId}/status", cohortId1)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(archiveBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ_ONLY"))
                .andExpect(jsonPath("$.archived_at").isNotEmpty());

        // Verify audit log in database
        final List<Map<String, Object>> auditLogs1 = jdbc.queryForList(
                "SELECT action, target_type, target_id, moderator_user_id, moderator_system_role, reason "
                        + "FROM moderation_audit_logs WHERE cohort_id = ?",
                cohortId1);

        assertThat(auditLogs1).hasSize(1);
        final Map<String, Object> log1 = auditLogs1.get(0);
        assertThat(log1.get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_ARCHIVE_COMMUNITY);
        assertThat(log1.get("target_type")).isEqualTo(ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY);
        assertThat(log1.get("target_id")).isEqualTo(cohortId1);
        assertThat(log1.get("moderator_user_id")).isEqualTo(adminUserId);
        assertThat(log1.get("moderator_system_role")).isEqualTo("ADMIN");
        assertThat(log1.get("reason")).isEqualTo("Cierre preventivo por moderacion");

        // 2. Reactivate community
        final String reactivateBody = """
                {
                    "status": "ACTIVE",
                    "reason": "Levantamiento de medidas preventivas"
                }
                """;

        mvc.perform(patch(BASE + "/{cohortId}/status", cohortId1)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reactivateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        final List<Map<String, Object>> auditLogs2 = jdbc.queryForList(
                "SELECT action, reason FROM moderation_audit_logs WHERE cohort_id = ? ORDER BY created_at ASC",
                cohortId1);

        assertThat(auditLogs2).hasSize(2);
        assertThat(auditLogs2.get(1).get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_REACTIVATE_COMMUNITY);
        assertThat(auditLogs2.get(1).get("reason")).isEqualTo("Levantamiento de medidas preventivas");
    }

    @Test
    @DisplayName("Admin reprovisions community and updates metadata with moderation audit")
    void adminReprovisionsCommunityWithAudit() throws Exception {
        final CourseClient.CourseCohort refreshedCohort = new CourseClient.CourseCohort(
                UUID.randomUUID(), "Backend Avanzado 2026", "ACTIVE", TestOrganizations.ORGANIZATION_ID,
                new CourseClient.CohortSettings("Cohorte B2026")
        );
        when(courseClient.getCohort(eq(cohortId1), eq(TestOrganizations.ORGANIZATION_ID))).thenReturn(refreshedCohort);

        final String reprovisionBody = """
                {
                    "reason": "Sincronizacion de nombre desde tpi-course"
                }
                """;

        mvc.perform(post(BASE + "/{cohortId}/reprovision", cohortId1)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reprovisionBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cohorte B2026"));

        // Verify community in database
        final String updatedName = jdbc.queryForObject(
                "SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, cohortId1);
        assertThat(updatedName).isEqualTo("Cohorte B2026");

        // Verify audit log in database
        final List<Map<String, Object>> auditLogs = jdbc.queryForList(
                "SELECT action, target_type, target_id, reason FROM moderation_audit_logs WHERE cohort_id = ?",
                cohortId1);

        assertThat(auditLogs).hasSize(1);
        assertThat(auditLogs.get(0).get("action")).isEqualTo(ModerationAuditLogEntity.ACTION_REPROVISION_COMMUNITY);
        assertThat(auditLogs.get(0).get("target_type")).isEqualTo(ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY);
        assertThat(auditLogs.get(0).get("reason")).isEqualTo("Sincronizacion de nombre desde tpi-course");
    }

    @Test
    @DisplayName("Admin gets unprovisioned community and provisions it on-demand with read-write transaction")
    void adminGetsUnprovisionedCommunityProvisionsIt() throws Exception {
        final UUID unprovisionedCohortId = UUID.randomUUID();
        final CourseClient.CourseCohort remoteCohort = new CourseClient.CourseCohort(
                UUID.randomUUID(), "Nueva Cohorte On-Demand", "ACTIVE", TestOrganizations.ORGANIZATION_ID,
                new CourseClient.CohortSettings("Cohorte On-Demand 2026")
        );
        when(courseClient.getCohort(eq(unprovisionedCohortId), eq(TestOrganizations.ORGANIZATION_ID)))
                .thenReturn(remoteCohort);

        mvc.perform(get(BASE + "/{cohortId}", unprovisionedCohortId)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(unprovisionedCohortId.toString()))
                .andExpect(jsonPath("$.name").value("Cohorte On-Demand 2026"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Verify community was actually inserted into database
        final String savedName = jdbc.queryForObject(
                "SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, unprovisionedCohortId);
        assertThat(savedName).isEqualTo("Cohorte On-Demand 2026");
    }

    @Test
    @DisplayName("Admin lists communities binding snake_case organization_id parameter")
    void adminListsWithOrganizationIdParam() throws Exception {
        // Matching organization_id succeeds
        mvc.perform(get(BASE)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .param("organization_id", TestOrganizations.ORGANIZATION_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        // Different organization_id yields 404 (multi-tenant boundary)
        final UUID otherOrg = UUID.randomUUID();
        mvc.perform(get(BASE)
                        .with(IdentityRequests.asUser(adminUserId, "ADMIN"))
                        .param("organization_id", otherOrg.toString()))
                .andExpect(status().isNotFound());
    }
}
