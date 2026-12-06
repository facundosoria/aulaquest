package com.utn.tpi.roadmap.graph.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-65.1 (HU-65, DEC-018): el catálogo cerrado de tipos de relación.
 */
class RelationTypeTest {

    /** Qué tipos tiene el catálogo. */
    @Nested
    class Catalog {

        /** Son exactamente los cinco de DEC-018, en su orden. */
        @Test
        void hasTheFiveTypesOfTheDecision() {
            assertEquals(List.of(RelationType.REQUIRES, RelationType.RECOMMENDS, RelationType.BELONGS_TO,
                    RelationType.RELATED_TO, RelationType.PART_OF), List.of(RelationType.values()));
        }

        /** Los informativos son los cuatro que no son REQUIRES. */
        @Test
        void informativeAreTheFourButRequires() {
            assertEquals(List.of(RelationType.RECOMMENDS, RelationType.BELONGS_TO, RelationType.RELATED_TO,
                    RelationType.PART_OF), RelationType.informative());
        }
    }

    /** Qué tipo afecta el desbloqueo (HU-65 CA4). */
    @Nested
    class Unlocking {

        /** REQUIRES afecta el desbloqueo. */
        @Test
        void requiresAffectsUnlock() {
            assertTrue(RelationType.REQUIRES.affectsUnlock());
        }

        /** Ningún informativo afecta el desbloqueo. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void informativeTypesDoNotAffectUnlock(RelationType type) {
            assertFalse(type.affectsUnlock());
        }

        /** REQUIRES vive en el árbol de reglas; los demás, como relación propia. */
        @ParameterizedTest
        @EnumSource(RelationType.class)
        void onlyNonUnlockingTypesAreStoredAsRelationships(RelationType type) {
            assertEquals(!type.affectsUnlock(), type.storedAsRelationship());
        }
    }

    /** Cómo viaja cada tipo en el JSON de la API. */
    @Nested
    class WireValue {

        /** Cada tipo se serializa en snake_case, en minúscula. */
        @ParameterizedTest
        @CsvSource({"REQUIRES, requires", "RECOMMENDS, recommends", "BELONGS_TO, belongs_to",
            "RELATED_TO, related_to", "PART_OF, part_of"})
        void eachTypeHasItsSnakeCaseValue(RelationType type, String expected) {
            assertEquals(expected, type.value());
        }

        /** El serializador de la API usa ese valor, no el nombre de la constante. */
        @Test
        void jacksonWritesTheWireValue() throws Exception {
            assertEquals("\"belongs_to\"", new ObjectMapper().writeValueAsString(RelationType.BELONGS_TO));
        }

        /** De ida y vuelta: cada valor de la API vuelve a su tipo. */
        @ParameterizedTest
        @EnumSource(RelationType.class)
        void fromValueReadsBackEveryType(RelationType type) {
            assertEquals(type, RelationType.fromValue(type.value()));
        }
    }

    /** Lo que no está en el catálogo se rechaza (base del 400 de T-18.7). */
    @Nested
    class Rejected {

        /** Un tipo inventado o con otra grafía no se acepta. */
        @ParameterizedTest
        @ValueSource(strings = {"causes", "is_a", "REQUIRES", "Related_To", "related to", " requires"})
        void anUnknownValueIsRejected(String value) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> RelationType.fromValue(value));

            assertTrue(error.getMessage().contains(value));
        }

        /** Un valor vacío o ausente tampoco. */
        @ParameterizedTest
        @NullAndEmptySource
        void anEmptyValueIsRejected(String value) {
            assertThrows(IllegalArgumentException.class, () -> RelationType.fromValue(value));
        }
    }
}
