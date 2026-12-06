package com.utn.tpi.roadmap;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-57.1 (HU-57): la migración V45 sobre una base que ya tiene roadmaps. Corre
 * Flyway real hasta V44 en una H2 propia, carga datos con el esquema viejo y
 * recién ahí aplica V45, igual que en una base de producción ya migrada.
 */
class RoadmapNameMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private final UUID course = UUID.randomUUID();

    private final UUID otherCourse = UUID.randomUUID();

    private final UUID primary = UUID.randomUUID();

    private final UUID secondary = UUID.randomUUID();

    private final UUID otherPrimary = UUID.randomUUID();

    /** Una sola conexión: H2 compila el CHECK de V45 en la sesión que lo crea. */
    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    @AfterEach
    void closeConnection() {
        dataSource.destroy();
    }

    @BeforeEach
    void migrateToV44WithData() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:v30-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
        migrate("44");
        insertRoadmap(secondary, course, false, Instant.parse("2026-01-01T00:00:00Z"));
        insertRoadmap(primary, course, true, Instant.parse("2026-02-01T00:00:00Z"));
        insertRoadmap(otherPrimary, otherCourse, true, Instant.parse("2026-01-01T00:00:00Z"));
    }

    /** El principal se llama "Roadmap principal"; otro del mismo curso se numera. */
    @Test
    void existingRoadmapsGetANameWithoutColliding() {
        migrate("45");

        assertEquals("Roadmap principal", nameOf(primary));
        assertEquals("Roadmap 2", nameOf(secondary));
        assertEquals("Roadmap principal", nameOf(otherPrimary));
    }

    /** Nadie tiene ajustes: sin fila, el curso admite un solo roadmap. */
    @Test
    void courseSettingsStartsEmptyAndDefaultsToASingleRoadmap() {
        migrate("45");

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM course_settings", Integer.class));
        jdbc.update("INSERT INTO course_settings (course_cohort_id, updated_at, created_at) VALUES (?, ?, ?)",
                course, now(), now());
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT multiple_roadmaps_allowed FROM course_settings WHERE course_cohort_id = ?",
                Boolean.class, course));
    }

    /**
     * El nombre es único por curso entre los vigentes sin distinguir mayúsculas;
     * el de un roadmap dado de baja se puede reusar, y otro curso no choca.
     */
    @Test
    void theNameIsUniquePerCourseAmongLiveRoadmaps() {
        migrate("45");

        assertThrows(DataIntegrityViolationException.class,
                () -> insertNamed(UUID.randomUUID(), course, "ROADMAP PRINCIPAL"));
        insertNamed(UUID.randomUUID(), otherCourse, "Roadmap 2");
        jdbc.update("UPDATE roadmap SET deleted_at = ? WHERE id = ?", now(), secondary);
        insertNamed(UUID.randomUUID(), course, "roadmap 2");
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM roadmap WHERE course_cohort_id = ? AND name = 'roadmap 2'", Integer.class, course));
    }

    /** El nombre es obligatorio. */
    @Test
    void theNameIsRequired() {
        migrate("45");

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at) VALUES (?, ?, ?, ?)",
                        UUID.randomUUID(), UUID.randomUUID(), false, now()));
    }

    private void migrate(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private void insertRoadmap(UUID id, UUID cohort, boolean isPrimary, Instant createdAt) {
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, is_primary) VALUES (?, ?, ?, ?, ?)",
                id, cohort, false, Timestamp.from(createdAt), isPrimary);
    }

    private void insertNamed(UUID id, UUID cohort, String name) {
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, name) VALUES (?, ?, ?, ?, ?)",
                id, cohort, false, now(), name);
    }

    private String nameOf(UUID roadmapId) {
        return jdbc.queryForObject("SELECT name FROM roadmap WHERE id = ?", String.class, roadmapId);
    }

    private static Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
