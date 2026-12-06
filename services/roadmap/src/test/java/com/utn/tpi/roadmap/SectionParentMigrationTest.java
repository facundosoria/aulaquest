package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-58.2 (HU-58 CA6): la migración V60 de las subsecciones. Corre Flyway real
 * en una H2 propia y prueba lo que la base protege aunque el servicio se
 * equivoque: el padre tiene que existir y una unidad no es hija de sí misma.
 */
@DisplayName("V60: subsecciones")
class SectionParentMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private static final String INSERT_CHILD = "INSERT INTO section "
            + "(id, roadmap_id, name, sort_order, created_at, parent_section_id) VALUES (?, ?, ?, ?, ?, ?)";

    private final UUID roadmap = UUID.randomUUID();

    private final UUID unit = UUID.randomUUID();

    private JdbcTemplate jdbc;

    /** Base nueva hasta la última migración, con un roadmap de una unidad. */
    @BeforeEach
    void migrateWithOneUnit() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:v60-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", roadmap, UUID.randomUUID(), TestOrganization.ID,
                false, now(), true, "Roadmap principal");
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) VALUES (?, ?, ?, ?, ?)",
                unit, roadmap, "Unidad 1", 1, now());
    }

    @Test
    void anExistingUnitStaysARoot() {
        assertNull(jdbc.queryForObject("SELECT parent_section_id FROM section WHERE id = ?", UUID.class, unit));
    }

    @Test
    void aSubsectionPointsToItsParent() {
        UUID child = UUID.randomUUID();

        jdbc.update(INSERT_CHILD, child, roadmap, "Zona A", 1, now(), unit);

        assertEquals(unit, jdbc.queryForObject(
                "SELECT parent_section_id FROM section WHERE id = ?", UUID.class, child));
    }

    @Test
    void severalSubsectionsShareTheSameParentAndOrder() {
        jdbc.update(INSERT_CHILD, UUID.randomUUID(), roadmap, "Zona A", 1, now(), unit);
        jdbc.update(INSERT_CHILD, UUID.randomUUID(), roadmap, "Zona B", 2, now(), unit);

        List<String> names = jdbc.queryForList(
                "SELECT name FROM section WHERE parent_section_id = ? ORDER BY sort_order", String.class, unit);

        assertEquals(List.of("Zona A", "Zona B"), names);
    }

    @Test
    void rejectsAParentThatDoesNotExist() {
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update(INSERT_CHILD, UUID.randomUUID(), roadmap, "Zona huérfana", 1, now(), UUID.randomUUID()));
    }

    @Test
    void rejectsAUnitThatIsItsOwnParent() {
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE section SET parent_section_id = id WHERE id = ?", unit));
    }

    @Test
    void theParentCannotBeRemovedPhysicallyWhileItHasSubsections() {
        jdbc.update(INSERT_CHILD, UUID.randomUUID(), roadmap, "Zona A", 1, now(), unit);

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("DELETE FROM section WHERE id = ?", unit));
    }

    @Test
    void theParentColumnIsIndexed() {
        List<String> indexes = jdbc.queryForList("SELECT index_name FROM information_schema.indexes "
                + "WHERE table_name = 'section'", String.class);

        assertTrue(indexes.contains("idx_section_parent"), () -> "índices de section: " + indexes);
    }

    private static Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
