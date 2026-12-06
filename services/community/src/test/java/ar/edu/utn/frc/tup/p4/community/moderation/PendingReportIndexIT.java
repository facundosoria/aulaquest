package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * The database, not the service check, is what keeps a reporter from having two pending reports
 * on the same content (issue #264).
 */
class PendingReportIndexIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID reporterId;
    private UUID targetId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        targetId = UUID.randomUUID();
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE"));
    }

    private void insertReport(UUID reporter, UUID target, String status) {
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'POST', ?, ?, 'SPAM', ?, ?)",
                UUID.randomUUID(), cohortId, target, reporter, status, Timestamp.from(Instant.now()));
    }

    @Test
    @DisplayName("El indice unico parcial de reportes pendientes existe")
    void indexExists() {
        final Integer found = jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'uq_content_reports_one_pending'", Integer.class);

        assertThat(found).isEqualTo(1);
    }

    @Test
    @DisplayName("Un segundo PENDING del mismo reportante sobre el mismo contenido se rechaza")
    void secondPendingIsRejected() {
        insertReport(reporterId, targetId, "PENDING");

        assertThatThrownBy(() -> insertReport(reporterId, targetId, "PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_content_reports_one_pending");
    }

    @Test
    @DisplayName("Otro reportante o otro contenido no chocan con el indice")
    void otherReporterOrTargetIsAllowed() {
        insertReport(reporterId, targetId, "PENDING");

        insertReport(UUID.randomUUID(), targetId, "PENDING");
        insertReport(reporterId, UUID.randomUUID(), "PENDING");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class)).isEqualTo(3);
    }

    @Test
    @DisplayName("Un reporte RESOLVED o DISMISSED no bloquea un PENDING nuevo")
    void closedReportsDoNotBlockANewPending() {
        insertReport(reporterId, targetId, "RESOLVED");
        insertReport(reporterId, targetId, "DISMISSED");

        insertReport(reporterId, targetId, "PENDING");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_reports WHERE status = 'PENDING'",
                Integer.class)).isEqualTo(1);
    }
}
