package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class V6MigrationParityTest {

    private static final String MIGRATION = "db/migration/V6__notification_trigger_catalog.sql";

    private String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }

    @Test
    void createsCatalogTableWithExpectedColumns() {
        String sql = migrationSql();
        List<String> expectedColumns = List.of(
                "id", "trigger_id", "trigger_name", "template_id", "status",
                "channel", "updated_by_admin_id", "created_at", "updated_at", "version");
        assertTrue(sql.contains("CREATE TABLE notification_trigger_catalog"),
                "migration must create notification_trigger_catalog");
        for (String column : expectedColumns) {
            assertTrue(sql.contains(column), "catalog table must define column " + column);
        }
    }

    @Test
    void enforcesUniqueTriggerId() {
        assertTrue(migrationSql().toUpperCase().contains("UNIQUE"),
                "trigger_id must be unique in the catalog table");
    }

    @Test
    void indexesCatalogByStatus() {
        assertTrue(migrationSql().contains("idx_notification_trigger_catalog_status"),
                "migration must index the catalog by status");
    }

    @Test
    void createsAuditTableWithExpectedColumns() {
        String sql = migrationSql();
        List<String> expectedColumns = List.of(
                "id", "trigger_id", "action", "admin_id", "reason",
                "previous_snapshot", "new_snapshot", "created_at");
        assertTrue(sql.contains("CREATE TABLE trigger_catalog_audit"),
                "migration must create trigger_catalog_audit");
        for (String column : expectedColumns) {
            assertTrue(sql.contains(column), "audit table must define column " + column);
        }
    }

    @Test
    void indexesAuditByTriggerAndCreatedAt() {
        assertTrue(migrationSql().contains("idx_trigger_catalog_audit_trigger_created"),
                "migration must index the audit table by (trigger_id, created_at)");
    }

    @Test
    void auditTableIsProtectedByPlpgsqlTrigger() {
        String sql = migrationSql().toUpperCase();
        assertTrue(sql.contains("BEFORE UPDATE OR DELETE"),
                "audit immutability must be enforced by a BEFORE UPDATE OR DELETE trigger");
        assertTrue(sql.contains("TRIGGER_CATALOG_AUDIT"),
                "the immutability trigger must target trigger_catalog_audit");
    }

    @Test
    void sqlStatusValuesMatchEntityEnum() {
        String sql = migrationSql().toUpperCase();
        assertTrue(Arrays.stream(TriggerStatus.values())
                        .map(Enum::name)
                        .allMatch(sql::contains),
                "all TriggerStatus values must exist in the migration");
    }

    @Test
    void sqlChannelValuesMatchEntityEnum() {
        String sql = migrationSql().toUpperCase();
        assertTrue(Arrays.stream(TriggerChannel.values())
                        .map(Enum::name)
                        .allMatch(sql::contains),
                "all TriggerChannel values must exist in the migration");
    }
}