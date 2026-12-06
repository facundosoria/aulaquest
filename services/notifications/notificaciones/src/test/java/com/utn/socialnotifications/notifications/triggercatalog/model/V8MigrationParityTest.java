package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Parity for the V8 migration adding the {@code system_required} column required by G02-T15.
 * V7 is already used by notification templates on develop.
 */
class V8MigrationParityTest {

    private static final String MIGRATION = "db/migration/V8__add_system_required_to_trigger_catalog.sql";

    private String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }

    @Test
    void addsMandatorySystemRequiredColumn() {
        String sql = migrationSql().toUpperCase();
        assertTrue(sql.contains("ALTER TABLE NOTIFICATION_TRIGGER_CATALOG"),
                "V8 must alter the trigger catalog table");
        assertTrue(sql.contains("SYSTEM_REQUIRED"), "V8 must add the system_required column");
        assertTrue(sql.contains("BOOLEAN"), "system_required must be boolean");
        assertTrue(sql.contains("DEFAULT FALSE"), "system_required must default to false");
    }
}
