package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.NullNode;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import static org.assertj.core.api.Assertions.assertThat;

class ItemPayloadNormalizerTest {

    @Test
    @DisplayName("Plan B: snake_case y claves simples conservan su forma")
    void camelToSnake_preservesCanonicalKeys() {
        assertEquals("options", ItemPayloadNormalizer.camelToSnake("options"));
        assertEquals("correct_index", ItemPayloadNormalizer.camelToSnake("correct_index"));
        assertEquals("", ItemPayloadNormalizer.camelToSnake(""));
        assertNull(ItemPayloadNormalizer.camelToSnake(null));
    }

    @Test
    @DisplayName("Plan B / HU59: camelCase se convierte a snake_case, incluidas siglas")
    void camelToSnake_convertsCamelCase() {
        assertEquals("correct_index", ItemPayloadNormalizer.camelToSnake("correctIndex"));
        assertEquals("correct_value", ItemPayloadNormalizer.camelToSnake("correctValue"));
        assertEquals("expected_value", ItemPayloadNormalizer.camelToSnake("expectedValue"));
        assertEquals("item_version_id", ItemPayloadNormalizer.camelToSnake("itemVersionId"));
        assertEquals("image_url", ItemPayloadNormalizer.camelToSnake("imageURL"));
        assertEquals("url_value", ItemPayloadNormalizer.camelToSnake("URLValue"));
        assertEquals("option_ids", ItemPayloadNormalizer.camelToSnake("_option__ids_"));
    }

    @Test
    @DisplayName("Plan B: null y valores escalares se preservan")
    void normalize_handlesNullAndScalar() {
        assertNull(ItemPayloadNormalizer.normalize(null));
        final JsonNode textNode = JsonNodeFactory.instance.textNode("hello");
        assertEquals(textNode, ItemPayloadNormalizer.normalize(textNode));
    }

    @Test
    @DisplayName("Plan B: objetos y arreglos anidados pasan a snake_case sin modificar valores ni el original")
    void normalize_convertsNestedObjectsAndArrays() {
        final ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("item_statement", "Pregunta");
        root.put("correctIndex", 2);
        root.put("formula", "baseValue * 2");
        root.put("name", "baseValue");

        final ArrayNode gaps = JsonNodeFactory.instance.arrayNode();
        final ObjectNode gap1 = JsonNodeFactory.instance.objectNode();
        gap1.put("correctIndex", 0);
        gaps.add(gap1);

        root.set("gapList", gaps);

        final JsonNode normalized = ItemPayloadNormalizer.normalize(root);

        assertTrue(normalized.has("item_statement"));
        assertEquals("Pregunta", normalized.get("item_statement").asText());
        assertTrue(normalized.has("correct_index"));
        assertEquals(2, normalized.get("correct_index").asInt());
        assertTrue(normalized.has("gap_list"));
        final JsonNode normalizedGaps = normalized.get("gap_list");
        assertEquals(1, normalizedGaps.size());
        assertTrue(normalizedGaps.get(0).has("correct_index"));
        assertEquals(0, normalizedGaps.get(0).get("correct_index").asInt());
        assertEquals("baseValue * 2", normalized.path("formula").asText());
        assertEquals("baseValue", normalized.path("name").asText());
        assertTrue(root.has("correctIndex"));
        assertEquals(normalized, ItemPayloadNormalizer.normalize(normalized));
    }

    /**
     * HU59 (#3019) - Casos borde de la normalizacion de claves de camelCase a snake_case.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final JsonMapper MAPPER = JsonMapper.builder().build();

        private static JsonNode json(final String text) {
            return MAPPER.readTree(text);
        }

        @Test
        @DisplayName("es una clase utilitaria no instanciable")
        void isUtilityClass() throws Exception {
            assertThat(Modifier.isFinal(ItemPayloadNormalizer.class.getModifiers())).isTrue();
            final Constructor<ItemPayloadNormalizer> constructor = ItemPayloadNormalizer.class.getDeclaredConstructor();
            assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
            constructor.setAccessible(true);
            assertThat(constructor.newInstance()).isNotNull();
        }

        @Nested
        @DisplayName("camelToSnake")
        class CamelToSnake {

            @ParameterizedTest(name = "{0} -> {1}")
            @CsvSource({
                    "correctOptionId, correct_option_id",
                    "correct_option_id, correct_option_id",
                    "answers, answers",
                    "A, a",
                    "a, a",
                    "Answer, answer",
                    "fuzzyTolerance, fuzzy_tolerance",
                    "HTTPResponse, http_response",
                    "parseHTTPResponse, parse_http_response",
                    "userID, user_id",
                    "ID, id",
                    "URL, url",
                    "itemV2, item_v2",
                    "item2Value, item2_value",
                    "_leading, leading",
                    "trailing_, trailing",
                    "__both__, both",
                    "double__under, double_under",
                    "camel_Snake, camel_snake",
                    "aB, a_b",
                    "ABc, a_bc",
                    "snake_CASE, snake_case",
                    "x1Y2Z3, x1_y2_z3",
                    "élèveNom, élève_nom",
                    "ÑandúRápido, ñandú_rápido"
            })
            void converts(final String input, final String expected) {
                assertThat(ItemPayloadNormalizer.camelToSnake(input)).isEqualTo(expected);
            }

            @Test
            @DisplayName("null sigue siendo null")
            void nullKey() {
                assertThat(ItemPayloadNormalizer.camelToSnake(null)).isNull();
            }

            @ParameterizedTest(name = "\"{0}\" collapses to empty")
            @ValueSource(strings = {"", "_", "__", "_____"})
            void onlySeparators(final String input) {
                assertThat(ItemPayloadNormalizer.camelToSnake(input)).isEmpty();
            }

            @ParameterizedTest(name = "idempotente para {0}")
            @ValueSource(strings = {"correctOptionId", "HTTPResponse", "__a__B__", "userID", "x1Y2Z3", "already_snake"})
            void isIdempotent(final String input) {
                final String once = ItemPayloadNormalizer.camelToSnake(input);
                assertThat(ItemPayloadNormalizer.camelToSnake(once)).isEqualTo(once);
            }

            @ParameterizedTest(name = "el resultado de {0} no tiene mayusculas ni guion bajo doble")
            @ValueSource(strings = {"AbcDefGhi", "ABCDef", "a__B__c", "_X_", "lowerUPPERlower"})
            void canonicalShape(final String input) {
                final String result = ItemPayloadNormalizer.camelToSnake(input);
                assertThat(result).isLowerCase().doesNotContain("__").doesNotStartWith("_").doesNotEndWith("_");
            }

            @Test
            @DisplayName("se conservan digitos y simbolos que no son guion bajo")
            void keepsOtherCharacters() {
                assertThat(ItemPayloadNormalizer.camelToSnake("a-b.c$d")).isEqualTo("a-b.c$d");
            }

            @Test
            @DisplayName("un espacio antes de una mayuscula igual recibe guion bajo (comportamiento actual)")
            void keepsSpaces() {
                assertThat(ItemPayloadNormalizer.camelToSnake("my Key")).isEqualTo("my _key");
            }
        }

        @Nested
        @DisplayName("normalize")
        class Normalize {

            @Test
            @DisplayName("null se devuelve tal cual")
            void nullNode() {
                assertThat(ItemPayloadNormalizer.normalize(null)).isNull();
            }

            @Test
            @DisplayName("NullNode se devuelve como la misma instancia")
            void nullNodeInstance() {
                assertThat(ItemPayloadNormalizer.normalize(NullNode.getInstance())).isSameAs(NullNode.getInstance());
            }

            @Test
            @DisplayName("MissingNode se devuelve como la misma instancia")
            void missingNode() {
                assertThat(ItemPayloadNormalizer.normalize(MissingNode.getInstance())).isSameAs(MissingNode.getInstance());
            }

            @ParameterizedTest(name = "el escalar {0} se devuelve sin cambios")
            @ValueSource(strings = {"\"camelCase\"", "42", "3.14", "true", "false"})
            void scalars(final String scalar) {
                final JsonNode node = json(scalar);
                assertThat(ItemPayloadNormalizer.normalize(node)).isSameAs(node);
            }

            @Test
            @DisplayName("objeto vacio y arreglo vacio quedan vacios")
            void emptyContainers() {
                assertThat(ItemPayloadNormalizer.normalize(json("{}"))).isEqualTo(json("{}"));
                assertThat(ItemPayloadNormalizer.normalize(json("[]"))).isEqualTo(json("[]"));
            }

            @Test
            @DisplayName("se normalizan objetos muy anidados dentro de arreglos")
            void deepNesting() {
                final JsonNode input = json("{\"outerKey\":[{\"innerKey\":{\"deepKey\":[[{\"lastKey\":1}]]}}]}");
                final JsonNode expected = json("{\"outer_key\":[{\"inner_key\":{\"deep_key\":[[{\"last_key\":1}]]}}]}");
                assertThat(ItemPayloadNormalizer.normalize(input)).isEqualTo(expected);
            }

            @Test
            @DisplayName("no se tocan los valores de texto que parecen camelCase")
            void valuesUntouched() {
                final JsonNode input = json("{\"variableName\":\"myVariable\",\"list\":[\"someValue\",\"otherValue\"]}");
                final JsonNode expected = json("{\"variable_name\":\"myVariable\",\"list\":[\"someValue\",\"otherValue\"]}");
                assertThat(ItemPayloadNormalizer.normalize(input)).isEqualTo(expected);
            }

            @Test
            @DisplayName("se conservan los valores nulos dentro de objetos")
            void nullValuesKept() {
                final JsonNode result = ItemPayloadNormalizer.normalize(json("{\"someKey\":null}"));
                assertThat(result.has("some_key")).isTrue();
                assertThat(result.get("some_key").isNull()).isTrue();
            }

            @Test
            @DisplayName("no se modifica el arbol de entrada")
            void inputNotMutated() {
                final JsonNode input = json("{\"camelKey\":{\"innerKey\":[1,2]}}");
                final JsonNode copy = input.deepCopy();
                ItemPayloadNormalizer.normalize(input);
                assertThat(input).isEqualTo(copy);
            }

            @Test
            @DisplayName("un objeto devuelve una instancia nueva, no la entrada")
            void newInstance() {
                final JsonNode input = json("{\"a\":1}");
                assertThat(ItemPayloadNormalizer.normalize(input)).isNotSameAs(input).isEqualTo(input);
            }

            @Test
            @DisplayName("se conserva el orden de las claves")
            void keyOrder() {
                final JsonNode result = ItemPayloadNormalizer.normalize(json("{\"zKey\":1,\"aKey\":2,\"mKey\":3}"));
                assertThat(result.propertyNames()).containsExactly("z_key", "a_key", "m_key");
            }

            @Test
            @DisplayName("si dos claves chocan gana la ultima (los choques se rechazan antes)")
            void collisionLastWins() {
                final JsonNode result = ItemPayloadNormalizer.normalize(json("{\"myKey\":1,\"my_key\":2}"));
                assertThat(result.size()).isEqualTo(1);
                assertThat(result.get("my_key").asInt()).isEqualTo(2);
            }

            @Test
            @DisplayName("los arreglos conservan tamano y orden")
            void arraysKeepOrder() {
                final JsonNode result = ItemPayloadNormalizer.normalize(json("[3,{\"bKey\":1},\"x\",null,[]]"));
                assertThat(result.size()).isEqualTo(5);
                assertThat(result.get(0).asInt()).isEqualTo(3);
                assertThat(result.get(1).has("b_key")).isTrue();
                assertThat(result.get(2).asText()).isEqualTo("x");
                assertThat(result.get(3).isNull()).isTrue();
                assertThat(result.get(4).isArray()).isTrue();
            }

            @Test
            @DisplayName("normalizar dos veces da el mismo arbol")
            void idempotent() {
                final JsonNode once = ItemPayloadNormalizer.normalize(
                        json("{\"correctOptionId\":\"x\",\"pairs\":[{\"leftId\":1,\"rightId\":2}]}"));
                assertThat(ItemPayloadNormalizer.normalize(once)).isEqualTo(once);
            }

            @Test
            @DisplayName("un objeto muy ancho se normaliza entero")
            void wideObject() {
                final var node = JsonNodeFactory.instance.objectNode();
                for (int i = 0; i < 500; i++) {
                    node.put("key" + i + "Value", i);
                }
                final JsonNode result = ItemPayloadNormalizer.normalize(node);
                assertThat(result.size()).isEqualTo(500);
                assertThat(result.get("key499_value").asInt()).isEqualTo(499);
            }

            @Test
            @DisplayName("una cadena de 200 niveles no desborda la pila")
            void deepChain() {
                final StringBuilder open = new StringBuilder();
                final StringBuilder close = new StringBuilder();
                for (int i = 0; i < 200; i++) {
                    open.append("{\"levelKey\":");
                    close.append('}');
                }
                JsonNode current = ItemPayloadNormalizer.normalize(json(open + "1" + close));
                for (int i = 0; i < 200; i++) {
                    assertThat(current.has("level_key")).isTrue();
                    current = current.get("level_key");
                }
                assertThat(current.asInt()).isEqualTo(1);
            }
        }
    }
}
