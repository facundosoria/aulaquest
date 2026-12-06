package com.utn.tpi.roadmap.graph;

import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-18.1 (HT-18, CA1 y CA5): el esquema de {@code neo4j/migrations} se aplica solo al
 * arrancar la app contra Neo4j, y la base rechaza ids repetidos. Corre contra
 * el Neo4j de Testcontainers; sin Docker, se salta.
 */
class GraphSchemaMigrationsTest extends Neo4jSpringTest {

    private Collection<String> names(String showStatement) {
        return neo4j.query(showStatement + " YIELD name RETURN name").fetchAs(String.class).all();
    }

    private void run(String cypher, String id) {
        neo4j.query(cypher).bind(id).to("id").run();
    }

    /** Lo que deja aplicado la migración al arrancar. */
    @Nested
    class AppliedOnStartup {

        /** Las dos migraciones quedan registradas en el historial de neo4j-migrations. */
        @Test
        void bothMigrationsAreRecorded() {
            Collection<String> versions = neo4j.query("MATCH (m:__Neo4jMigration) RETURN m.version AS version")
                    .fetchAs(String.class).all();

            assertTrue(versions.containsAll(List.of("0001", "0002")), () -> "Historial: " + versions);
        }

        /** Hay una restricción de unicidad del id por cada etiqueta del modelo. */
        @ParameterizedTest
        @ValueSource(strings = {"roadmap_id_unique", "section_id_unique", "node_id_unique", "rule_id_unique"})
        void eachLabelHasAUniqueIdConstraint(String constraint) {
            assertTrue(names("SHOW CONSTRAINTS").contains(constraint));
        }

        /** Las aristas con id propio tampoco lo pueden repetir. */
        @ParameterizedTest
        @ValueSource(strings = {"operand_id_unique", "recommends_id_unique", "belongs_to_id_unique",
            "related_to_id_unique", "part_of_id_unique"})
        void eachVisibleEdgeHasAUniqueIdConstraint(String constraint) {
            assertTrue(names("SHOW CONSTRAINTS").contains(constraint));
        }

        /** Los índices de búsqueda del modelo están creados. */
        @ParameterizedTest
        @ValueSource(strings = {"roadmap_course_cohort", "section_course_section", "node_type"})
        void theLookupIndexesExist(String index) {
            assertTrue(names("SHOW INDEXES").contains(index));
        }
    }

    /** Lo que la base rechaza gracias al esquema. */
    @Nested
    class Enforced {

        /** Dos nodos con el mismo id no pueden convivir. */
        @Test
        void aRepeatedNodeIdIsRejected() {
            String id = UUID.randomUUID().toString();
            run("CREATE (:Node {id: $id})", id);

            assertThrows(DataAccessException.class, () -> run("CREATE (:Node {id: $id})", id));
        }

        /** Dos secciones con el mismo id tampoco. */
        @Test
        void aRepeatedSectionIdIsRejected() {
            String id = UUID.randomUUID().toString();
            run("CREATE (:Section {id: $id})", id);

            assertThrows(DataAccessException.class, () -> run("CREATE (:Section {id: $id})", id));
        }

        /** Dos operandos con el mismo id, aunque cuelguen de reglas distintas, se rechazan. */
        @Test
        void aRepeatedOperandIdIsRejected() {
            String id = UUID.randomUUID().toString();
            run("CREATE (:Rule {id: randomUUID()})-[:HAS_OPERAND {id: $id}]->(:Node {id: randomUUID()})", id);

            assertThrows(DataAccessException.class, () ->
                    run("CREATE (:Rule {id: randomUUID()})-[:HAS_OPERAND {id: $id}]->(:Node {id: randomUUID()})", id));
        }

        /** El mismo id en etiquetas distintas es válido: la unicidad es por etiqueta. */
        @Test
        void theSameIdInDifferentLabelsIsAllowed() {
            String id = UUID.randomUUID().toString();
            run("CREATE (:Node {id: $id})", id);

            assertDoesNotThrow(() -> run("CREATE (:Section {id: $id})", id));
        }
    }
}
