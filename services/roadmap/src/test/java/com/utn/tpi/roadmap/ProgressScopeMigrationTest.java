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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-17.3 (HT-17): la migración V44 sobre una base con movimientos de XP. Corre
 * Flyway real hasta V27 en una H2 propia, carga datos con el esquema viejo y
 * recién ahí aplica V44, igual que en una base de producción ya migrada.
 */
class ProgressScopeMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private final UUID course = UUID.randomUUID();

    private final UUID courseWithoutRoadmap = UUID.randomUUID();

    private final UUID primary = UUID.randomUUID();

    private final UUID secondary = UUID.randomUUID();

    private final UUID primarySection = UUID.randomUUID();

    private final UUID secondarySection = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    /**
     * Una sola conexión para Flyway y las consultas: H2 compila el CHECK en la
     * sesión que lo crea y falla si esa sesión ya se cerró.
     */
    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    @AfterEach
    void closeConnection() {
        dataSource.destroy();
    }

    @BeforeEach
    void migrateToV27WithData() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:v29-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
        migrateTo("27");
        insertRoadmap(primary, true);
        insertRoadmap(secondary, false);
        insertSection(primarySection, primary);
        insertSection(secondarySection, secondary);
    }

    /**
     * Cada movimiento queda con el roadmap de su sección; el que no tiene
     * sección, con el principal del curso; sin roadmap en el curso, null. Todos
     * quedan contados en el curso: hasta V27 todo sumaba a total_xp.
     */
    @Test
    void movementsAreBackfilledWithTheRoadmapOfTheirSection() {
        UUID inPrimary = insertMovement(course, primarySection);
        UUID inSecondary = insertMovement(course, secondarySection);
        UUID withoutSection = insertMovement(course, null);
        UUID orphan = insertMovement(courseWithoutRoadmap, null);

        migrateTo("44");

        assertEquals(primary, roadmapOf(inPrimary));
        assertEquals(secondary, roadmapOf(inSecondary));
        assertEquals(primary, roadmapOf(withoutSection));
        assertNull(roadmapOf(orphan));
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM xp_movement", Integer.class));
        assertEquals(List.of(true), jdbc.queryForList(
                "SELECT DISTINCT counted_in_course FROM xp_movement", Boolean.class));
    }

    /** Todos los roadmaps quedan en COURSE: nada cambia hasta que el profesor elija (HU-57). */
    @Test
    void everyRoadmapStartsInCourseMode() {
        migrateTo("44");

        assertEquals(List.of("COURSE", "COURSE"),
                jdbc.queryForList("SELECT progress_scope FROM roadmap", String.class));
        UUID created = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at) VALUES (?, ?, ?, ?)",
                created, course, false, Timestamp.from(Instant.now()));
        assertEquals("COURSE", jdbc.queryForObject(
                "SELECT progress_scope FROM roadmap WHERE id = ?", String.class, created));
    }

    /** El modo solo admite COURSE o ROADMAP. */
    @Test
    void theModeOnlyTakesKnownValues() {
        migrateTo("44");

        jdbc.update("UPDATE roadmap SET progress_scope = 'ROADMAP' WHERE id = ?", secondary);
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE roadmap SET progress_scope = 'COHORT' WHERE id = ?", secondary));
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private void insertRoadmap(UUID id, boolean isPrimary) {
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, is_primary) VALUES (?, ?, ?, ?, ?)",
                id, course, false, Timestamp.from(Instant.now()), isPrimary);
    }

    private void insertSection(UUID id, UUID roadmapId) {
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) VALUES (?, ?, ?, ?, ?)",
                id, roadmapId, "Unidad", 1, Timestamp.from(Instant.now()));
    }

    private UUID insertMovement(UUID cohort, UUID sectionId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO xp_movement (id, event_id, course_cohort_id, student_id, challenge_id, section_id, xp, "
                + "recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", id, UUID.randomUUID(), cohort, student,
                UUID.randomUUID(), sectionId, 100, Timestamp.from(Instant.now()));
        return id;
    }

    private UUID roadmapOf(UUID movementId) {
        return jdbc.queryForObject("SELECT roadmap_id FROM xp_movement WHERE id = ?", UUID.class, movementId);
    }
}
