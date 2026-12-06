package com.utn.tpi.roadmap;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-17.1 (HT-17): la migración V27 sobre una base que ya tiene roadmaps. Corre
 * Flyway real hasta V26 en una H2 propia, carga datos con el esquema viejo y
 * recién ahí aplica V27, igual que en una base de producción ya migrada.
 * La variante PostgreSQL llega al mismo esquema con un índice único parcial.
 */
class RoadmapPrimaryMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private final UUID activeCourse = UUID.randomUUID();

    private final UUID archivedCourse = UUID.randomUUID();

    private final UUID deletedCourse = UUID.randomUUID();

    private final UUID activeRoadmap = UUID.randomUUID();

    private final UUID archivedRoadmap = UUID.randomUUID();

    private final UUID deletedRoadmap = UUID.randomUUID();

    private final UUID section = UUID.randomUUID();

    private DriverManagerDataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void migrateToV26WithData() {
        dataSource = new DriverManagerDataSource("jdbc:h2:mem:v27-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        migrateTo("26");
        insertRoadmap(activeRoadmap, activeCourse, false, null);
        insertRoadmap(archivedRoadmap, archivedCourse, true, null);
        insertRoadmap(deletedRoadmap, deletedCourse, false, Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) VALUES (?, ?, ?, ?, ?)",
                section, activeRoadmap, "Unidad 1", 1, Timestamp.from(Instant.now()));
    }

    /**
     * Cada curso queda con exactamente un principal, también el archivado y el
     * dado de baja, y no se pierde ni cambia ninguna fila.
     */
    @Test
    void everyExistingRoadmapBecomesTheOnlyPrimaryOfItsCourse() {
        migrateTo("27");

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, course_cohort_id, archived, deleted_at, is_primary FROM roadmap");
        assertEquals(3, rows.size());
        for (Map<String, Object> row : rows) {
            assertEquals(Boolean.TRUE, row.get("is_primary"));
        }
        assertEquals(Set.of(activeCourse, archivedCourse, deletedCourse), Set.copyOf(
                jdbc.queryForList("SELECT course_cohort_id FROM roadmap WHERE is_primary", UUID.class)));
        assertEquals(archivedCourse, jdbc.queryForObject(
                "SELECT course_cohort_id FROM roadmap WHERE id = ? AND archived", UUID.class, archivedRoadmap));
        assertEquals(deletedCourse, jdbc.queryForObject(
                "SELECT course_cohort_id FROM roadmap WHERE id = ? AND deleted_at IS NOT NULL", UUID.class,
                deletedRoadmap));
        assertEquals(activeRoadmap, jdbc.queryForObject(
                "SELECT roadmap_id FROM section WHERE id = ?", UUID.class, section));
    }

    /**
     * Después de V27 el curso admite un segundo roadmap no principal, pero no un
     * segundo principal; y la cohorte sigue siendo obligatoria.
     */
    @Test
    void afterV27ACourseTakesMoreRoadmapsButOnlyOnePrimary() {
        migrateTo("27");

        insertRoadmap(UUID.randomUUID(), activeCourse, false, null);
        insertRoadmap(UUID.randomUUID(), activeCourse, false, null);
        assertEquals(3, jdbc.queryForObject(
                "SELECT count(*) FROM roadmap WHERE course_cohort_id = ?", Integer.class, activeCourse));

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO roadmap (id, course_cohort_id, archived, created_at, is_primary) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), activeCourse, false, Timestamp.from(Instant.now()), true));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO roadmap (id, archived, created_at) VALUES (?, ?, ?)",
                UUID.randomUUID(), false, Timestamp.from(Instant.now())));
    }

    /**
     * Antes de V27 (control del test anterior): el mismo segundo roadmap del
     * curso choca con el UNIQUE heredado de V1.
     */
    @Test
    void beforeV27ASecondRoadmapOfTheCourseIsRejected() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insertRoadmap(UUID.randomUUID(), activeCourse, false, null));
        assertTrue(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'roadmap' AND column_name = 'is_primary'", String.class).isEmpty());
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM roadmap", Integer.class));
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private void insertRoadmap(UUID id, UUID course, boolean archived, Timestamp deletedAt) {
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, deleted_at) VALUES (?, ?, ?, ?, ?)",
                id, course, archived, Timestamp.from(Instant.now()), deletedAt);
    }
}
