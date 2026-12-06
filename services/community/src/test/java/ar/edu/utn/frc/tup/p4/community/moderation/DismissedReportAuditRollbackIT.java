package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Fuerza el fallo del registro de auditoria al rechazar un reporte y comprueba que el rechazo se revierte.
 * Vive aparte de {@link DismissedReportAuditEndpointIT} porque el spy le da su propio contexto de Spring.
 */
class DismissedReportAuditRollbackIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @MockitoSpyBean
    private ModerationAuditLogJpaRepository auditLogJpaRepository;

    private UUID cohortId;
    private UUID adminId;
    private UUID reportId;
    private UUID otherReportId;

    @BeforeEach
    void setUp() {
        Mockito.reset(auditLogJpaRepository);
        cohortId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE"));
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta reportada", "Contenido de la pregunta reportada");
        reportId = insertReport(postId, UUID.randomUUID());
        otherReportId = insertReport(postId, UUID.randomUUID());
    }

    private UUID insertReport(final UUID postId, final UUID reporter) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'POST', ?, ?, 'SPAM', 'PENDING', ?)",
                id, cohortId, postId, reporter, Timestamp.from(Instant.now()));
        return id;
    }

    private String statusOf(final UUID id) {
        return jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, id);
    }

    @Test
    @DisplayName("Si falla el registro de auditoria, el rechazo se revierte y los reportes siguen PENDING")
    void auditFailureRollsBackTheDismissal() throws Exception {
        doThrow(new RuntimeException("boom")).when(auditLogJpaRepository).save(any(ModerationAuditLogEntity.class));

        mvc.perform(patch("/api/community/reports/{reportId}", reportId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"no incumple\"}"))
                .andExpect(status().is5xxServerError());

        assertThat(statusOf(reportId)).isEqualTo("PENDING");
        assertThat(statusOf(otherReportId)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT reviewed_by_user_id FROM content_reports WHERE id = ?",
                UUID.class, reportId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM moderation_audit_logs WHERE cohort_id = ?",
                Integer.class, cohortId)).isZero();
    }
}
