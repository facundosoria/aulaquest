package com.utn.tpi.roadmap.graph.model;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-65.1: las relaciones informativas de un nodo se acceden por tipo del catálogo.
 */
class GraphNodeTest {

    /** Acceso a las relaciones con {@code relations(RelationType)}. */
    @Nested
    class RelationsByType {

        /** Cada tipo informativo devuelve su propia lista, la misma que guarda Neo4j. */
        @Test
        void eachTypeReturnsItsOwnList() {
            GraphNode node = new GraphNode();

            assertSame(node.getRecommends(), node.relations(RelationType.RECOMMENDS));
            assertSame(node.getBelongsTo(), node.relations(RelationType.BELONGS_TO));
            assertSame(node.getRelatedTo(), node.relations(RelationType.RELATED_TO));
            assertSame(node.getPartOf(), node.relations(RelationType.PART_OF));
        }

        /** Un nodo nuevo no tiene relaciones de ningún tipo. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void aNewNodeHasNoRelations(RelationType type) {
            assertTrue(new GraphNode().relations(type).isEmpty());
        }

        /** Lo que se carga por un tipo queda solo en ese tipo. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void addingByTypeFillsOnlyThatType(RelationType type) {
            GraphNode node = new GraphNode();
            node.relations(type).add(new NodeRelation());

            int total = RelationType.informative().stream()
                    .mapToInt(other -> node.relations(other).size())
                    .sum();

            assertEquals(1, node.relations(type).size());
            assertEquals(1, total);
        }

        /** REQUIRES no es una relación del nodo: se explica que vive en las reglas. */
        @Test
        void requiresIsRejectedWithAnExplanation() {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> new GraphNode().relations(RelationType.REQUIRES));

            assertTrue(error.getMessage().contains("árbol de reglas"));
        }
    }
}
