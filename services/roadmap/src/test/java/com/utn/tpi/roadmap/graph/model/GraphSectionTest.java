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
 * T-65.1: las relaciones informativas de una sección se acceden por tipo del catálogo.
 */
class GraphSectionTest {

    /** Acceso a las relaciones con {@code relations(RelationType)}. */
    @Nested
    class RelationsByType {

        /** Cada tipo informativo devuelve su propia lista, la misma que guarda Neo4j. */
        @Test
        void eachTypeReturnsItsOwnList() {
            GraphSection section = new GraphSection();

            assertSame(section.getRecommends(), section.relations(RelationType.RECOMMENDS));
            assertSame(section.getBelongsTo(), section.relations(RelationType.BELONGS_TO));
            assertSame(section.getRelatedTo(), section.relations(RelationType.RELATED_TO));
            assertSame(section.getPartOf(), section.relations(RelationType.PART_OF));
        }

        /** Lo que se carga por un tipo queda solo en ese tipo. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void addingByTypeFillsOnlyThatType(RelationType type) {
            GraphSection section = new GraphSection();
            section.relations(type).add(new SectionRelation());

            int total = RelationType.informative().stream()
                    .mapToInt(other -> section.relations(other).size())
                    .sum();

            assertEquals(1, section.relations(type).size());
            assertEquals(1, total);
        }

        /** REQUIRES no es una relación de la sección: se explica que vive en las reglas. */
        @Test
        void requiresIsRejectedWithAnExplanation() {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> new GraphSection().relations(RelationType.REQUIRES));

            assertTrue(error.getMessage().contains("árbol de reglas"));
        }
    }
}
