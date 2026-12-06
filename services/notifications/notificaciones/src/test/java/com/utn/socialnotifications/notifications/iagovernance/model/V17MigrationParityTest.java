package com.utn.socialnotifications.notifications.iagovernance.model;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class V17MigrationParityTest {

    private static final String MIGRATION = "db/migration/V17__ia_governance_alerts.sql";

    private String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }

    @Test
    void createsAlertsTableWithEveryMandatoryField() {
        String sql = migrationSql();
        List<String> expectedColumns = List.of(
                "id", "recipient_id", "recipient_type", "event_type", "course_id",
                "deviation_metric", "severity", "target_url", "event_date", "is_read",
                "read_at", "created_at", "source_event_id");
        assertTrue(sql.contains("CREATE TABLE ia_governance_alerts"),
                "migration must create ia_governance_alerts");
        for (String column : expectedColumns) {
            assertTrue(sql.contains(column), "alerts table must define column " + column);
        }
    }

    @Test
    void createsProjectionTableWithExpectedColumns() {
        String sql = migrationSql();
        List<String> expectedColumns = List.of(
                "course_id", "status", "last_deviation_score", "approved_at",
                "approved_by_docente_id", "course_status", "starts_at", "titular_docente_id",
                "updated_at");
        assertTrue(sql.contains("CREATE TABLE course_ia_calibration"),
                "migration must create course_ia_calibration");
        for (String column : expectedColumns) {
            assertTrue(sql.contains(column), "projection table must define column " + column);
        }
    }

    @Test
    void constrainsEnumColumnsToTheModelledValues() {
        String sql = migrationSql();
        assertTrue(sql.contains("'DOCENTE', 'ADMIN'"), "recipient_type must be constrained");
        assertTrue(sql.contains("'CURSO_SIN_CALIBRACION', 'DESVIO_RECALIBRACION'"),
                "event_type must be constrained");
        assertTrue(sql.contains("'ADVERTENCIA', 'CRITICA'"), "severity must be constrained");
        assertTrue(sql.contains("'NO_CALIBRADA', 'EN_PROCESO', 'APROBADA'"),
                "calibration status must be constrained");
        assertTrue(sql.contains("'DRAFT', 'ACTIVE', 'CLOSED'"), "course status must be constrained");
    }

    @Test
    void requiresTheDeviationMetricOnlyForDeviationAlerts() {
        assertTrue(migrationSql().contains("chk_ia_governance_alerts_deviation_required"),
                "a deviation alert must carry its measured deviation at the database level");
    }

    @Test
    void requiresApprovalDataOnApprovedCalibrations() {
        assertTrue(migrationSql().contains("chk_course_ia_calibration_approval_data"),
                "an approved calibration must record who approved it and when");
    }

    @Test
    void deduplicatesPreventiveAlertsPerCourseRecipientAndSeverity() {
        String sql = migrationSql();
        assertTrue(sql.contains("uk_ia_governance_alerts_preventive"),
                "preventive alerts must be deduplicated");
        assertTrue(sql.contains("WHERE event_type = 'CURSO_SIN_CALIBRACION'"),
                "the dedup index must be partial so repeated deviations stay allowed");
    }

    @Test
    void deduplicatesTheAlertsOfOneConsumedEvent() {
        String sql = migrationSql();
        assertTrue(sql.contains("uk_ia_governance_alerts_source_event"),
                "a redelivered event must not raise its alerts twice");
        assertTrue(sql.contains("WHERE source_event_id IS NOT NULL"),
                "the index must be partial so the preventive job, which has no source event, is unaffected");
    }

    @Test
    void indexesTheRecipientFeedAndTheAdminCourseView() {
        String sql = migrationSql();
        assertTrue(sql.contains("idx_ia_governance_alerts_recipient_unread"),
                "migration must index the recipient feed");
        assertTrue(sql.contains("idx_ia_governance_alerts_course"),
                "migration must index the global course view used by ADMIN");
    }

    @Test
    void indexesTheProjectionForThePreventiveScan() {
        assertTrue(migrationSql().contains("idx_course_ia_calibration_draft_start"),
                "the daily scan must be able to filter draft courses by start date");
    }
}
