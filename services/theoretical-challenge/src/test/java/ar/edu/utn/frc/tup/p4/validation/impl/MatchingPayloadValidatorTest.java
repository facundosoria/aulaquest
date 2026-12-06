package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class MatchingPayloadValidatorTest {

    private final MatchingPayloadValidator validator = new MatchingPayloadValidator();

    private static JsonNode payload(final String[] left, final String[] right) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("left", arrayOf(left));
        node.set("right", arrayOf(right));
        return node;
    }

    private static ArrayNode arrayOf(final String... values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String value : values) {
            array.add(value);
        }
        return array;
    }

    private static JsonNode pairs(final String[][] entries) {
        final ArrayNode pairsNode = JsonNodeFactory.instance.arrayNode();
        for (final String[] entry : entries) {
            final ObjectNode pair = JsonNodeFactory.instance.objectNode();
            pair.put("left", entry[0]);
            pair.put("right", entry[1]);
            pairsNode.add(pair);
        }
        return JsonNodeFactory.instance.objectNode().set("pairs", pairsNode);
    }

    @Test
    @DisplayName("supportedType is MATCHING")
    void supportedType_isMatching() {
        assertEquals(ItemType.MATCHING, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 2 - pairs that reference real elements of both sides are valid")
    void validate_acceptsPairsThatReferenceRealElements() {
        JsonNode payload = payload(new String[] {"A", "B"}, new String[] {"1", "2"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}, {"B", "2"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("An empty left list is rejected pointing at payload.left")
    void validate_rejectsAnEmptyLeftList() {
        JsonNode payload = payload(new String[0], new String[] {"1"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("payload.left", "item.payload.matching.left_required")));
    }

    @Test
    @DisplayName("Missing pairs is rejected pointing at criterion.pairs")
    void validate_rejectsMissingPairs() {
        JsonNode payload = payload(new String[] {"A"}, new String[] {"1"});
        JsonNode criterion = JsonNodeFactory.instance.objectNode();

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertEquals(List.of(new PayloadViolation("criterion.pairs", "item.criterion.matching.pairs_required")), violations);
    }

    @Test
    @DisplayName("A pair referencing an element outside the payload is rejected")
    void validate_rejectsAPairReferencingAnUnknownElement() {
        JsonNode payload = payload(new String[] {"A"}, new String[] {"1"});
        JsonNode criterion = pairs(new String[][] {{"A", "not-a-real-element"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertEquals(List.of(new PayloadViolation("criterion.pairs", "item.criterion.matching.unknown_right_element")), violations);
    }

    @Test
    @DisplayName("The same left element in two pairs is rejected as an ambiguous key")
    void validate_rejectsDuplicateLeftInPairs() {
        JsonNode payload = payload(new String[] {"A", "B"}, new String[] {"1", "2"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}, {"A", "2"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("criterion.pairs", "item.criterion.matching.duplicate_left")));
    }

    @Test
    @DisplayName("Left elements that are objects instead of text are rejected")
    void validate_rejectsNonTextElements() {
        final ObjectNode payload = JsonNodeFactory.instance.objectNode();
        final ArrayNode leftArray = JsonNodeFactory.instance.arrayNode();
        leftArray.add(JsonNodeFactory.instance.objectNode().put("id", "A"));
        payload.set("left", leftArray);
        payload.set("right", arrayOf("1"));
        JsonNode criterion = pairs(new String[][] {{"A", "1"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("payload", "item.payload.matching.elements_must_be_text")));
    }

    @Test
    @DisplayName("Duplicate elements in payload.left are rejected")
    void validate_rejectsDuplicateLeftElements() {
        JsonNode payload = payload(new String[] {"A", "A"}, new String[] {"1", "2"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("payload.left", "item.payload.matching.duplicate_left_elements")));
    }

    @Test
    @DisplayName("Duplicate elements in payload.right are rejected")
    void validate_rejectsDuplicateRightElements() {
        JsonNode payload = payload(new String[] {"A", "B"}, new String[] {"1", "1"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}, {"B", "1"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("payload.right", "item.payload.matching.duplicate_right_elements")));
    }

    @Test
    @DisplayName("An unpaired left element is rejected pointing at criterion.pairs")
    void validate_rejectsUnpairedLeftElement() {
        JsonNode payload = payload(new String[] {"A", "B"}, new String[] {"1", "2"});
        JsonNode criterion = pairs(new String[][] {{"A", "1"}});

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.contains(new PayloadViolation("criterion.pairs", "item.criterion.matching.unpaired_left_element")));
    }

    /**
     * HU12, HU59 (#3020) - Casos borde de la validacion de payload y criterion de emparejar.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final JsonMapper MAPPER = JsonMapper.builder().build();
        private static final String VALID_PAYLOAD = "{\"left\":[\"a\",\"b\"],\"right\":[\"1\",\"2\"]}";
        private static final String VALID_CRITERION =
                "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"2\"}]}";

        private final MatchingPayloadValidator validator = new MatchingPayloadValidator();

        private static JsonNode json(final String text) {
            return MAPPER.readTree(text);
        }

        private List<String> keys(final String payload, final String criterion) {
            return validator.validate(json(payload), json(criterion)).stream()
                    .map(PayloadViolation::messageKey).toList();
        }

        @Test
        @DisplayName("soporta MATCHING")
        void supportedType() {
            assertThat(validator.supportedType()).isEqualTo(ItemType.MATCHING);
        }

        @Test
        @DisplayName("una clave completa uno a uno es valida")
        void valid() {
            assertThat(keys(VALID_PAYLOAD, VALID_CRITERION)).isEmpty();
        }

        @Test
        @DisplayName("un elemento por lado es el minimo y es valido")
        void minimal() {
            assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                    .isEmpty();
        }

        @Test
        @DisplayName("varios izquierdos pueden compartir el mismo derecho")
        void sharedRight() {
            assertThat(keys("{\"left\":[\"a\",\"b\"],\"right\":[\"1\"]}",
                    "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"1\"}]}")).isEmpty();
        }

        @Test
        @DisplayName("se admiten distractores de mas a la derecha")
        void distractors() {
            assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\",\"2\",\"3\"]}",
                    "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}")).isEmpty();
        }

        @Test
        @DisplayName("la comparacion es exacta: importan mayusculas y espacios")
        void exactComparison() {
            assertThat(keys("{\"left\":[\"A\"],\"right\":[\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1 \"}]}"))
                    .contains("item.criterion.matching.unknown_left_element",
                            "item.criterion.matching.unknown_right_element");
        }

        @Nested
        @DisplayName("lados del payload")
        class Sides {

            @Test
            @DisplayName("faltan left y right")
            void missingBoth() {
                assertThat(keys("{}", VALID_CRITERION)).startsWith(
                        "item.payload.matching.left_required", "item.payload.matching.right_required");
            }

            @Test
            @DisplayName("solo la izquierda vacia")
            void emptyLeft() {
                assertThat(keys("{\"left\":[],\"right\":[\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .contains("item.payload.matching.left_required")
                        .doesNotContain("item.payload.matching.right_required");
            }

            @Test
            @DisplayName("solo la derecha vacia")
            void emptyRight() {
                assertThat(keys("{\"left\":[\"a\"],\"right\":[]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .contains("item.payload.matching.right_required")
                        .doesNotContain("item.payload.matching.left_required");
            }

            @ParameterizedTest(name = "left {0} no es arreglo")
            @ValueSource(strings = {"\"a\"", "{}", "null", "1"})
            void leftNotArray(final String raw) {
                assertThat(keys("{\"left\":" + raw + ",\"right\":[\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .contains("item.payload.matching.left_required")
                        .doesNotContain("item.payload.matching.elements_must_be_text");
            }

            @Test
            @DisplayName("elementos repetidos a la izquierda")
            void duplicateLeft() {
                assertThat(keys("{\"left\":[\"a\",\"a\"],\"right\":[\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .contains("item.payload.matching.duplicate_left_elements");
            }

            @Test
            @DisplayName("elementos repetidos a la derecha")
            void duplicateRight() {
                assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\",\"1\"]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .containsExactly("item.payload.matching.duplicate_right_elements");
            }

            @Test
            @DisplayName("elementos que solo difieren en mayusculas no son repetidos")
            void caseIsNotDuplicate() {
                assertThat(keys("{\"left\":[\"a\",\"A\"],\"right\":[\"1\"]}",
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"A\",\"right\":\"1\"}]}")).isEmpty();
            }

            @ParameterizedTest(name = "elemento que no es texto {0}")
            @ValueSource(strings = {"1", "true", "null", "{}", "[]"})
            void nonTextElement(final String raw) {
                assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\"," + raw + "]}",
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .contains("item.payload.matching.elements_must_be_text");
            }

            @Test
            @DisplayName("los elementos que no son texto se informan una vez aunque esten de los dos lados")
            void nonTextBothSidesOnce() {
                final List<String> result = keys("{\"left\":[\"a\",1],\"right\":[\"1\",2]}",
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}");
                assertThat(result.stream().filter("item.payload.matching.elements_must_be_text"::equals)).hasSize(1);
            }
        }

        @Nested
        @DisplayName("pares del criterion")
        class Pairs {

            @ParameterizedTest(name = "el criterion {0} no tiene pares usables")
            @ValueSource(strings = {"{}", "{\"pairs\":[]}", "{\"pairs\":null}", "{\"pairs\":{}}", "{\"pairs\":\"a\"}", "[]"})
            void pairsRequired(final String raw) {
                assertThat(keys(VALID_PAYLOAD, raw)).containsExactly("item.criterion.matching.pairs_required");
            }

            @Test
            @DisplayName("sin pares se saltean los demas controles de pares")
            void stopsAtPairsRequired() {
                assertThat(keys("{\"left\":[],\"right\":[]}", "{}")).containsExactly(
                        "item.payload.matching.left_required",
                        "item.payload.matching.right_required",
                        "item.criterion.matching.pairs_required");
            }

            @Test
            @DisplayName("un elemento izquierdo desconocido")
            void unknownLeft() {
                assertThat(keys(VALID_PAYLOAD,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"2\"},{\"left\":\"z\",\"right\":\"1\"}]}"))
                        .containsExactly("item.criterion.matching.unknown_left_element");
            }

            @Test
            @DisplayName("un elemento derecho desconocido")
            void unknownRight() {
                assertThat(keys(VALID_PAYLOAD,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"9\"}]}"))
                        .containsExactly("item.criterion.matching.unknown_right_element");
            }

            @Test
            @DisplayName("varios elementos desconocidos se informan una vez por lado")
            void unknownOncePerSide() {
                final List<String> result = keys(VALID_PAYLOAD,
                        "{\"pairs\":[{\"left\":\"x\",\"right\":\"8\"},{\"left\":\"y\",\"right\":\"9\"}]}");
                assertThat(result.stream().filter("item.criterion.matching.unknown_left_element"::equals)).hasSize(1);
                assertThat(result.stream().filter("item.criterion.matching.unknown_right_element"::equals)).hasSize(1);
            }

            @Test
            @DisplayName("el mismo izquierdo emparejado dos veces es ambiguo")
            void duplicateLeftPair() {
                assertThat(keys(VALID_PAYLOAD,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"a\",\"right\":\"2\"},{\"left\":\"b\",\"right\":\"2\"}]}"))
                        .containsExactly("item.criterion.matching.duplicate_left");
            }

            @Test
            @DisplayName("el mismo par dos veces igual es izquierdo repetido")
            void identicalPairTwice() {
                assertThat(keys(VALID_PAYLOAD,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"2\"}]}"))
                        .containsExactly("item.criterion.matching.duplicate_left");
            }

            @Test
            @DisplayName("un elemento izquierdo sin par")
            void unpairedLeft() {
                assertThat(keys(VALID_PAYLOAD, "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"))
                        .containsExactly("item.criterion.matching.unpaired_left_element");
            }

            @Test
            @DisplayName("un par sin sus campos es desconocido de los dos lados")
            void emptyPairObject() {
                assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\"]}", "{\"pairs\":[{}]}")).containsExactly(
                        "item.criterion.matching.unknown_left_element",
                        "item.criterion.matching.unknown_right_element",
                        "item.criterion.matching.unpaired_left_element");
            }

            @Test
            @DisplayName("un par que no es objeto es desconocido de los dos lados")
            void pairNotObject() {
                assertThat(keys("{\"left\":[\"a\"],\"right\":[\"1\"]}", "{\"pairs\":[\"a\"]}")).contains(
                        "item.criterion.matching.unknown_left_element",
                        "item.criterion.matching.unknown_right_element");
            }

            @Test
            @DisplayName("un elemento vacio puede referenciarse con un lado de par vacio")
            void emptyStringElement() {
                assertThat(keys("{\"left\":[\"\"],\"right\":[\"\"]}", "{\"pairs\":[{}]}")).isEmpty();
            }

            @Test
            @DisplayName("cada violacion apunta al campo correcto")
            void fields() {
                final List<PayloadViolation> violations = validator.validate(json("{\"left\":[\"a\",\"a\"],\"right\":[]}"),
                        json("{\"pairs\":[{\"left\":\"z\",\"right\":\"9\"}]}"));
                assertThat(violations).extracting(PayloadViolation::field)
                        .containsExactly("payload.right", "payload.left", "criterion.pairs", "criterion.pairs",
                                "criterion.pairs");
            }
        }

        @Test
        @DisplayName("una clave grande y valida se valida entera")
        void large() {
            final StringBuilder left = new StringBuilder();
            final StringBuilder right = new StringBuilder();
            final StringBuilder pairs = new StringBuilder();
            for (int i = 0; i < 300; i++) {
                final String sep = i == 0 ? "" : ",";
                left.append(sep).append("\"l").append(i).append('"');
                right.append(sep).append("\"r").append(i).append('"');
                pairs.append(sep).append("{\"left\":\"l").append(i).append("\",\"right\":\"r").append(i).append("\"}");
            }
            assertThat(keys("{\"left\":[" + left + "],\"right\":[" + right + "]}", "{\"pairs\":[" + pairs + "]}"))
                    .isEmpty();
        }
    }
}
