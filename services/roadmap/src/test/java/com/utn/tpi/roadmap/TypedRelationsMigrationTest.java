package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-65.5 (HU-65, DEC-021): la migración V38 de las relaciones con tipo. Corre
 * Flyway real en una H2 propia y prueba las restricciones que protegen a las
 * tablas aunque la aplicación se equivoque: solo los cuatro tipos que no
 * bloquean, nada de relaciones consigo mismo, una sola fila por par y tipo, y
 * cada tabla une piezas de su propio nivel.
 */
@DisplayName("V38: relaciones con tipo")
class TypedRelationsMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private static final String INSERT_NODE_RELATION = "INSERT INTO node_relation "
            + "(id, roadmap_id, source_id, target_id, relation_type, created_at) VALUES (?, ?, ?, ?, ?, ?)";

    private static final String INSERT_SECTION_RELATION = "INSERT INTO section_relation "
            + "(id, roadmap_id, source_id, target_id, relation_type, created_at) VALUES (?, ?, ?, ?, ?, ?)";

    private static final String INSERT_HIDDEN_TYPE = "INSERT INTO roadmap_hidden_relation_type "
            + "(id, roadmap_id, relation_type, created_at) VALUES (?, ?, ?, ?)";

    private final UUID roadmap = UUID.randomUUID();

    private final UUID firstSection = UUID.randomUUID();

    private final UUID secondSection = UUID.randomUUID();

    private final UUID firstNode = UUID.randomUUID();

    private final UUID secondNode = UUID.randomUUID();

    private JdbcTemplate jdbc;

    /**
     * Base nueva hasta la última migración, con un roadmap de dos secciones y
     * dos nodos en la primera.
     */
    @BeforeEach
    void migrateWithOneRoadmap() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:v38-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        // El nombre es obligatorio desde V45 (T-57.1).
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, is_primary, name, organization_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", roadmap, UUID.randomUUID(), false, now(), true,
                "Roadmap principal", TestOrganization.ID);
        insertSection(firstSection, 1);
        insertSection(secondSection, 2);
        insertNode(firstNode, 1);
        insertNode(secondNode, 2);
    }

    @Nested
    @DisplayName("node_relation")
    class NodeRelations {

        @ParameterizedTest(name = "acepta {0}")
        @ValueSource(strings = {"RECOMMENDS", "BELONGS_TO", "RELATED_TO", "PART_OF"})
        void acceptsEachInformativeType(String type) {
            jdbc.update(INSERT_NODE_RELATION, UUID.randomUUID(), roadmap, firstNode, secondNode, type, now());

            assertEquals(type, jdbc.queryForObject(
                    "SELECT relation_type FROM node_relation WHERE source_id = ?", String.class, firstNode));
        }

        @Test
        void rejectsRequiresBecauseItLivesInNodePrerequisite() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_NODE_RELATION,
                    UUID.randomUUID(), roadmap, firstNode, secondNode, "REQUIRES", now()));
        }

        @Test
        void rejectsATypeOutsideTheCatalog() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_NODE_RELATION,
                    UUID.randomUUID(), roadmap, firstNode, secondNode, "CAUSES", now()));
        }

        @Test
        void rejectsANodeRelatedToItself() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_NODE_RELATION,
                    UUID.randomUUID(), roadmap, firstNode, firstNode, "RELATED_TO", now()));
        }

        @Test
        void rejectsTheSamePairAndTypeTwiceEvenAfterASoftDelete() {
            jdbc.update(INSERT_NODE_RELATION, UUID.randomUUID(), roadmap, firstNode, secondNode, "RELATED_TO", now());
            jdbc.update("UPDATE node_relation SET deleted_at = ?", now());

            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_NODE_RELATION,
                    UUID.randomUUID(), roadmap, firstNode, secondNode, "RELATED_TO", now()));
        }

        @Test
        void acceptsTheSamePairWithAnotherType() {
            jdbc.update(INSERT_NODE_RELATION, UUID.randomUUID(), roadmap, firstNode, secondNode, "RELATED_TO", now());
            jdbc.update(INSERT_NODE_RELATION, UUID.randomUUID(), roadmap, firstNode, secondNode, "RECOMMENDS", now());

            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM node_relation", Integer.class));
        }

        @Test
        void startsVisibleAndWithoutLabel() {
            jdbc.update(INSERT_NODE_RELATION, UUID.randomUUID(), roadmap, firstNode, secondNode, "PART_OF", now());

            assertEquals(Boolean.TRUE, jdbc.queryForObject("SELECT visible FROM node_relation", Boolean.class));
            assertEquals(null, jdbc.queryForObject("SELECT label FROM node_relation", String.class));
        }

        @Test
        void rejectsSectionsAsEndpoints() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_NODE_RELATION,
                    UUID.randomUUID(), roadmap, firstSection, secondSection, "RELATED_TO", now()));
        }
    }

    @Nested
    @DisplayName("section_relation")
    class SectionRelations {

        @Test
        void acceptsAnInformativeTypeBetweenSections() {
            jdbc.update(INSERT_SECTION_RELATION, UUID.randomUUID(), roadmap, firstSection, secondSection,
                    "BELONGS_TO", now());

            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM section_relation", Integer.class));
        }

        @Test
        void rejectsRequiresBecauseItLivesInSectionPrerequisite() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_SECTION_RELATION,
                    UUID.randomUUID(), roadmap, firstSection, secondSection, "REQUIRES", now()));
        }

        @Test
        void rejectsASectionRelatedToItself() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_SECTION_RELATION,
                    UUID.randomUUID(), roadmap, firstSection, firstSection, "PART_OF", now()));
        }

        @Test
        void rejectsNodesAsEndpoints() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_SECTION_RELATION,
                    UUID.randomUUID(), roadmap, firstNode, secondNode, "PART_OF", now()));
        }
    }

    @Nested
    @DisplayName("roadmap_hidden_relation_type")
    class HiddenTypes {

        @ParameterizedTest(name = "acepta ocultar {0}")
        @ValueSource(strings = {"REQUIRES", "RECOMMENDS", "BELONGS_TO", "RELATED_TO", "PART_OF"})
        void acceptsHidingEveryCatalogType(String type) {
            jdbc.update(INSERT_HIDDEN_TYPE, UUID.randomUUID(), roadmap, type, now());

            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM roadmap_hidden_relation_type", Integer.class));
        }

        @Test
        void rejectsATypeOutsideTheCatalog() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_HIDDEN_TYPE,
                    UUID.randomUUID(), roadmap, "IS_A", now()));
        }

        @Test
        void rejectsHidingTheSameTypeTwiceInARoadmap() {
            jdbc.update(INSERT_HIDDEN_TYPE, UUID.randomUUID(), roadmap, "BELONGS_TO", now());

            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_HIDDEN_TYPE,
                    UUID.randomUUID(), roadmap, "BELONGS_TO", now()));
        }

        @Test
        void rejectsAnUnknownRoadmap() {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(INSERT_HIDDEN_TYPE,
                    UUID.randomUUID(), UUID.randomUUID(), "BELONGS_TO", now()));
        }
    }

    private void insertSection(UUID id, int sortOrder) {
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) VALUES (?, ?, ?, ?, ?)",
                id, roadmap, "Unidad " + sortOrder, sortOrder, now());
    }

    private void insertNode(UUID id, int sortOrder) {
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                id, firstSection, "CONTENT", "Lectura " + sortOrder, sortOrder, now());
    }

    private static Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
