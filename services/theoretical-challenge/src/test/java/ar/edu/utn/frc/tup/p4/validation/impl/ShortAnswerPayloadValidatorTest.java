package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Nested;
import tools.jackson.databind.node.NullNode;
import static org.assertj.core.api.Assertions.assertThat;

class ShortAnswerPayloadValidatorTest {

    private final ShortAnswerPayloadValidator validator = new ShortAnswerPayloadValidator();

    private static JsonNode emptyPayload() {
        return JsonNodeFactory.instance.objectNode();
    }

    private static JsonNode answers(final String... values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String value : values) {
            array.add(value);
        }
        return JsonNodeFactory.instance.objectNode().set("answers", array);
    }

    private static ObjectNode roscoPayload(final String letter, final String mode) {
        final ObjectNode payload = JsonNodeFactory.instance.objectNode();
        if (letter != null) {
            payload.put("letter", letter);
        }
        if (mode != null) {
            payload.put("mode", mode);
        }
        return payload;
    }

    @Test
    @DisplayName("TIP-06: Rosco acepta respuestas NFD con enie")
    void acceptsNfdRoscoAnswer() {
        var mapper = JsonMapper.builder().build();
        assertTrue(validator.validate(mapper.readTree("{\"letter\":\"Ñ\",\"mode\":\"CONTAINS\"}"),
                mapper.readTree("{\"answers\":[\"can\u0303a\"]}")).isEmpty());
    }

    @Test
    @DisplayName("supportedType is SHORT_ANSWER")
    void supportedType_isShortAnswer() {
        assertEquals(ItemType.SHORT_ANSWER, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 1 - at least one valid answer is accepted")
    void validate_acceptsAtLeastOneValidAnswer() {
        final List<PayloadViolation> violations = validator.validate(emptyPayload(), answers("Madrid"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Multiple valid answers are accepted")
    void validate_acceptsMultipleValidAnswers() {
        final List<PayloadViolation> violations = validator.validate(emptyPayload(), answers("Madrid", "madrid"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("An empty answers array is rejected pointing at criterion.answers")
    void validate_rejectsAnEmptyAnswersArray() {
        final List<PayloadViolation> violations = validator.validate(emptyPayload(), answers());

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.answers", "item.criterion.short_answer.answers_min_size"),
                violations.get(0));
    }

    @Test
    @DisplayName("A missing answers field is rejected pointing at criterion.answers")
    void validate_rejectsAMissingAnswersField() {
        final List<PayloadViolation> violations = validator.validate(emptyPayload(), JsonNodeFactory.instance.objectNode());

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.answers", "item.criterion.short_answer.answers_min_size"),
                violations.get(0));
    }

    @Test
    @DisplayName("A blank answer is rejected pointing at criterion.answers")
    void validate_rejectsABlankAnswer() {
        final List<PayloadViolation> violations = validator.validate(emptyPayload(), answers("Madrid", "  "));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.answers", "item.criterion.short_answer.answers_must_not_be_blank"),
                violations.get(0));
    }

    @Test
    @DisplayName("A non-text answer is rejected pointing at criterion.answers")
    void validate_rejectsANonTextAnswer() {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        array.add(JsonNodeFactory.instance.objectNode().put("id", "a"));
        final JsonNode criterion = JsonNodeFactory.instance.objectNode().set("answers", array);

        final List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.answers", "item.criterion.short_answer.answers_must_be_text"),
                violations.get(0));
    }

    @Test
    @DisplayName("A payload that is not an object is rejected")
    void validate_rejectsAPayloadThatIsNotAnObject() {
        final List<PayloadViolation> violations = validator.validate(JsonNodeFactory.instance.arrayNode(), answers("Madrid"));

        assertTrue(violations.contains(new PayloadViolation("payload", "item.payload.short_answer.must_be_object")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "Z", "Ñ"})
    @DisplayName("HU75 - Valid Rosco letters [A, Z, Ñ] are accepted")
    void validate_acceptsValidRoscoLetters(final String letter) {
        final ObjectNode payload = roscoPayload(letter, "STARTS_WITH");
        final String ans = "A".equals(letter) ? "Algoritmo" : ("Z".equals(letter) ? "Zoológico" : "Ñandú");
        final List<PayloadViolation> violations = validator.validate(payload, answers(ans));

        assertTrue(violations.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "0", "9"})
    @DisplayName("HU75 - Digits in letter field are rejected with snake_case error code")
    void validate_rejectsDigitsInLetter(final String letter) {
        final ObjectNode payload = roscoPayload(letter, "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("1test"));

        assertTrue(violations.contains(
                new PayloadViolation("payload.letter", "item.payload.short_answer.invalid_letter")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"#", "@", "!", "-", "$"})
    @DisplayName("HU75 - Symbols in letter field are rejected with snake_case error code")
    void validate_rejectsSymbolsInLetter(final String letter) {
        final ObjectNode payload = roscoPayload(letter, "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("test"));

        assertTrue(violations.contains(
                new PayloadViolation("payload.letter", "item.payload.short_answer.invalid_letter")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "z", "ñ", "AB"})
    @DisplayName("HU75 - Lowercase letters and multi-character strings in letter field are rejected")
    void validate_rejectsLowercaseOrMultiCharLetter(final String letter) {
        final ObjectNode payload = roscoPayload(letter, "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.contains(
                new PayloadViolation("payload.letter", "item.payload.short_answer.invalid_letter")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"STARTS_WITH", "CONTAINS"})
    @DisplayName("HU75 - Valid exact uppercase modes are accepted")
    void validate_acceptsValidModes(final String mode) {
        final ObjectNode payload = roscoPayload("A", mode);
        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"starts_with", "contains", "StartsWith", "CONTAINS_ALL", "INVALID"})
    @DisplayName("HU75 - Lowercase or invalid modes are rejected with snake_case error code")
    void validate_rejectsInvalidModes(final String mode) {
        final ObjectNode payload = roscoPayload("A", mode);
        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.contains(
                new PayloadViolation("payload.mode", "item.payload.short_answer.invalid_mode")));
    }

    @Test
    @DisplayName("HU75 - Non-string mode is rejected with snake_case error code")
    void validate_rejectsNonStringMode() {
        final ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("letter", "A");
        payload.put("mode", 123);

        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.contains(
                new PayloadViolation("payload.mode", "item.payload.short_answer.invalid_mode")));
    }

    @Test
    @DisplayName("HU75 - Non-boolean fuzzy_tolerance string 'true' is rejected")
    void validate_rejectsStringFuzzyTolerance() {
        final ObjectNode criterion = (ObjectNode) answers("Algoritmo");
        criterion.put("fuzzy_tolerance", "true");

        final List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertTrue(violations.contains(
                new PayloadViolation("criterion.fuzzy_tolerance",
                        "item.criterion.short_answer.fuzzy_tolerance_must_be_boolean")));
    }

    @Test
    @DisplayName("HU75 - Non-boolean fuzzy_tolerance number 1 is rejected")
    void validate_rejectsNumericFuzzyTolerance() {
        final ObjectNode criterion = (ObjectNode) answers("Algoritmo");
        criterion.put("fuzzy_tolerance", 1);

        final List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertTrue(violations.contains(
                new PayloadViolation("criterion.fuzzy_tolerance",
                        "item.criterion.short_answer.fuzzy_tolerance_must_be_boolean")));
    }

    @Test
    @DisplayName("HU75 - Boolean fuzzy_tolerance is accepted")
    void validate_acceptsBooleanFuzzyTolerance() {
        final ObjectNode criterion = (ObjectNode) answers("Algoritmo");
        criterion.put("fuzzy_tolerance", true);

        final List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU75 - Letter 'A' with STARTS_WITH and 'Algoritmo' passes coherence check")
    void validate_coherenceStartsWithMatchPasses() {
        final ObjectNode payload = roscoPayload("A", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU75 - Letter 'A' with STARTS_WITH and 'BFF' fails coherence check")
    void validate_coherenceStartsWithMismatchFails() {
        final ObjectNode payload = roscoPayload("A", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("BFF"));

        assertTrue(violations.contains(
                new PayloadViolation("criterion.answers",
                        "item.criterion.short_answer.answer_does_not_match_letter_condition")));
    }

    @Test
    @DisplayName("HU75 - Letter 'Q' with CONTAINS and 'CQRS' passes coherence check")
    void validate_coherenceContainsMatchPasses() {
        final ObjectNode payload = roscoPayload("Q", "CONTAINS");
        final List<PayloadViolation> violations = validator.validate(payload, answers("CQRS"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU75 - Letter 'Ñ' with CONTAINS and 'Diseño' passes coherence check")
    void validate_coherenceContainsWithEnyePasses() {
        final ObjectNode payload = roscoPayload("Ñ", "CONTAINS");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Diseño"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU75 - Letter 'Ñ' with STARTS_WITH and 'Algoritmo' fails coherence check")
    void validate_coherenceStartsWithEnyeMismatchFails() {
        final ObjectNode payload = roscoPayload("Ñ", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Algoritmo"));

        assertTrue(violations.contains(
                new PayloadViolation("criterion.answers",
                        "item.criterion.short_answer.answer_does_not_match_letter_condition")));
    }

    @Test
    @DisplayName("HU75 - Letter 'Ñ' does not accept answers starting with 'N' (Ñ != N)")
    void validate_coherenceEnyeDoesNotMatchN() {
        final ObjectNode payload = roscoPayload("Ñ", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("nube"));

        assertTrue(violations.contains(
                new PayloadViolation("criterion.answers",
                        "item.criterion.short_answer.answer_does_not_match_letter_condition")));
    }

    @Test
    @DisplayName("HU75 - Letter 'Ñ' with STARTS_WITH and 'Ñandú' passes coherence check")
    void validate_coherenceEnyeStartsWithPasses() {
        final ObjectNode payload = roscoPayload("Ñ", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Ñandú"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU75 - Letter 'N' does not accept answers starting with 'Ñ' (N != Ñ)")
    void validate_coherenceNDoesNotMatchEnye() {
        final ObjectNode payload = roscoPayload("N", "STARTS_WITH");
        final List<PayloadViolation> violations = validator.validate(payload, answers("Ñandú"));

        assertTrue(violations.contains(
                new PayloadViolation("criterion.answers",
                        "item.criterion.short_answer.answer_does_not_match_letter_condition")));
    }

    @Test
    @DisplayName("HU75 - Letter 'Ñ' with CONTAINS does not accept answers with only 'N'")
    void validate_coherenceEnyeContainsDoesNotMatchOnlyN() {
        final ObjectNode payload = roscoPayload("Ñ", "CONTAINS");
        final List<PayloadViolation> violations = validator.validate(payload, answers("contenedor"));

        assertTrue(violations.contains(
                new PayloadViolation("criterion.answers",
                        "item.criterion.short_answer.answer_does_not_match_letter_condition")));
    }

    /**
     * HU37, HU75 - Casos borde de la validacion de payload y criterion de respuesta corta,
     * incluida la letra, el modo y la condicion de letra de Rosco.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final JsonMapper MAPPER = JsonMapper.builder().build();
        private static final String ANSWERS = "criterion.answers";

        private final ShortAnswerPayloadValidator validator = new ShortAnswerPayloadValidator();

        private static ObjectNode answers(final String... values) {
            final ObjectNode criterion = MAPPER.createObjectNode();
            final ArrayNode array = criterion.putArray("answers");
            for (final String value : values) {
                array.add(value);
            }
            return criterion;
        }

        private static ObjectNode rosco(final String letter, final String mode) {
            return MAPPER.createObjectNode().put("letter", letter).put("mode", mode);
        }

        private List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
            return validator.validate(payload, criterion);
        }

        private static List<String> keys(final List<PayloadViolation> violations) {
            return violations.stream().map(PayloadViolation::messageKey).toList();
        }

        @Test
        @DisplayName("soporta SHORT_ANSWER")
        void supportedType() {
            assertThat(validator.supportedType()).isEqualTo(ItemType.SHORT_ANSWER);
        }

        @Test
        @DisplayName("un payload minimo con una respuesta es valido")
        void minimalValid() {
            assertThat(validate(MAPPER.createObjectNode(), answers("x"))).isEmpty();
        }

        @Nested
        @DisplayName("payload")
        class Payload {

            @ParameterizedTest(name = "el payload {0} no es objeto")
            @ValueSource(strings = {"[]", "\"x\"", "1", "true", "null"})
            void notObject(final String raw) {
                assertThat(validate(MAPPER.readTree(raw), answers("x")))
                        .containsExactly(new PayloadViolation("payload", "item.payload.short_answer.must_be_object"));
            }

            @Test
            @DisplayName("se toleran campos desconocidos en el payload")
            void unknownFields() {
                assertThat(validate(MAPPER.createObjectNode().put("hint", "x").put("max_len", 10), answers("x")))
                        .isEmpty();
            }

            @Test
            @DisplayName("letter y mode nulos explicitos se tratan como ausentes")
            void nullRoscoFields() {
                final ObjectNode payload = MAPPER.createObjectNode();
                payload.putNull("letter");
                payload.putNull("mode");
                assertThat(validate(payload, answers("x"))).isEmpty();
            }
        }

        @Nested
        @DisplayName("letra de Rosco")
        class Letter {

            @ParameterizedTest(name = "la letra [{0}] es valida")
            @ValueSource(strings = {"A", "Z", "Ñ", " M ", "Ñ"})
            void valid(final String letter) {
                final ObjectNode payload = MAPPER.createObjectNode().put("letter", letter);
                assertThat(validate(payload, answers("x"))).isEmpty();
            }

            @ParameterizedTest(name = "la letra [{0}] es invalida")
            @ValueSource(strings = {"", " ", "a", "ñ", "AB", "1", "Á", "Ç", "-", "AA"})
            void invalid(final String letter) {
                final ObjectNode payload = MAPPER.createObjectNode().put("letter", letter);
                assertThat(validate(payload, answers("x")))
                        .containsExactly(new PayloadViolation("payload.letter", "item.payload.short_answer.invalid_letter"));
            }

            @Test
            @DisplayName("una letra que no es texto es invalida")
            void nonText() {
                final ObjectNode payload = MAPPER.createObjectNode().put("letter", 65);
                assertThat(keys(validate(payload, answers("x")))).containsExactly("item.payload.short_answer.invalid_letter");
            }
        }

        @Nested
        @DisplayName("modo de Rosco")
        class Mode {

            @ParameterizedTest(name = "el modo [{0}] es valido")
            @ValueSource(strings = {"STARTS_WITH", "CONTAINS", " CONTAINS ", "STARTS_WITH\t"})
            void valid(final String mode) {
                final ObjectNode payload = MAPPER.createObjectNode().put("mode", mode);
                assertThat(validate(payload, answers("x"))).isEmpty();
            }

            @ParameterizedTest(name = "el modo [{0}] es invalido")
            @ValueSource(strings = {"", "starts_with", "contains", "ENDS_WITH", "STARTSWITH", "STARTS WITH"})
            void invalid(final String mode) {
                final ObjectNode payload = MAPPER.createObjectNode().put("mode", mode);
                assertThat(validate(payload, answers("x")))
                        .containsExactly(new PayloadViolation("payload.mode", "item.payload.short_answer.invalid_mode"));
            }

            @Test
            @DisplayName("un modo que no es texto es invalido")
            void nonText() {
                final ObjectNode payload = MAPPER.createObjectNode().put("mode", true);
                assertThat(keys(validate(payload, answers("x")))).containsExactly("item.payload.short_answer.invalid_mode");
            }
        }

        @Nested
        @DisplayName("respuestas del criterion")
        class Answers {

            @Test
            @DisplayName("faltan las respuestas")
            void missing() {
                assertThat(validate(MAPPER.createObjectNode(), MAPPER.createObjectNode()))
                        .containsExactly(new PayloadViolation(ANSWERS, "item.criterion.short_answer.answers_min_size"));
            }

            @Test
            @DisplayName("respuestas vacias")
            void empty() {
                assertThat(keys(validate(MAPPER.createObjectNode(), answers())))
                        .containsExactly("item.criterion.short_answer.answers_min_size");
            }

            @ParameterizedTest(name = "answers {0} no es arreglo")
            @ValueSource(strings = {"{\"answers\":\"x\"}", "{\"answers\":{}}", "{\"answers\":null}", "{\"answers\":1}"})
            void notArray(final String raw) {
                assertThat(keys(validate(MAPPER.createObjectNode(), MAPPER.readTree(raw))))
                        .containsExactly("item.criterion.short_answer.answers_min_size");
            }

            @ParameterizedTest(name = "answers {0} debe ser texto")
            @ValueSource(strings = {"{\"answers\":[1]}", "{\"answers\":[\"x\",null]}", "{\"answers\":[[\"x\"]]}",
                    "{\"answers\":[true]}", "{\"answers\":[{\"a\":\"x\"}]}"})
            void notText(final String raw) {
                assertThat(keys(validate(MAPPER.createObjectNode(), MAPPER.readTree(raw))))
                        .containsExactly("item.criterion.short_answer.answers_must_be_text");
            }

            @ParameterizedTest(name = "la respuesta [{0}] esta en blanco")
            @ValueSource(strings = {"", " ", "\t", "\n", "  \t\n "})
            void blank(final String value) {
                assertThat(keys(validate(MAPPER.createObjectNode(), answers("ok", value))))
                        .containsExactly("item.criterion.short_answer.answers_must_not_be_blank");
            }

            @Test
            @DisplayName("se admiten respuestas repetidas")
            void duplicates() {
                assertThat(validate(MAPPER.createObjectNode(), answers("x", "x", "X"))).isEmpty();
            }

            @Test
            @DisplayName("un criterion que no es objeto informa que faltan las respuestas")
            void criterionNotObject() {
                assertThat(keys(validate(MAPPER.createObjectNode(), MAPPER.readTree("[]"))))
                        .containsExactly("item.criterion.short_answer.answers_min_size");
            }
        }

        @Nested
        @DisplayName("fuzzy_tolerance")
        class FuzzyTolerance {

            @ParameterizedTest(name = "fuzzy_tolerance {0} se acepta")
            @ValueSource(strings = {"true", "false", "null"})
            void accepted(final String raw) {
                final ObjectNode criterion = answers("x");
                criterion.set("fuzzy_tolerance", MAPPER.readTree(raw));
                assertThat(validate(MAPPER.createObjectNode(), criterion)).isEmpty();
            }

            @ParameterizedTest(name = "fuzzy_tolerance {0} se rechaza")
            @ValueSource(strings = {"\"true\"", "1", "0", "[]", "{}", "\"yes\""})
            void rejected(final String raw) {
                final ObjectNode criterion = answers("x");
                criterion.set("fuzzy_tolerance", MAPPER.readTree(raw));
                assertThat(validate(MAPPER.createObjectNode(), criterion)).containsExactly(new PayloadViolation(
                        "criterion.fuzzy_tolerance", "item.criterion.short_answer.fuzzy_tolerance_must_be_boolean"));
            }
        }

        @Nested
        @DisplayName("condicion de letra de Rosco")
        class Condition {

            private static final String MISMATCH = "item.criterion.short_answer.answer_does_not_match_letter_condition";

            @Test
            @DisplayName("STARTS_WITH ignora tildes y mayusculas")
            void startsWithAccent() {
                assertThat(validate(rosco("A", "STARTS_WITH"), answers("Árbol", "abeja"))).isEmpty();
            }

            @Test
            @DisplayName("STARTS_WITH N rechaza una respuesta que empieza con enie")
            void nIsNotEnie() {
                assertThat(keys(validate(rosco("N", "STARTS_WITH"), answers("Ñandú")))).containsExactly(MISMATCH);
            }

            @Test
            @DisplayName("STARTS_WITH Ñ rechaza una respuesta que empieza con n")
            void enieIsNotN() {
                assertThat(keys(validate(rosco("Ñ", "STARTS_WITH"), answers("nariz")))).containsExactly(MISMATCH);
            }

            @Test
            @DisplayName("STARTS_WITH Ñ acepta una respuesta con enie NFD")
            void enieNfd() {
                assertThat(validate(rosco("Ñ", "STARTS_WITH"), answers("ñandu"))).isEmpty();
            }

            @Test
            @DisplayName("una letra Ñ en NFD funciona como Ñ")
            void enieLetterNfd() {
                assertThat(validate(rosco("Ñ", "STARTS_WITH"), answers("ñandu"))).isEmpty();
            }

            @Test
            @DisplayName("CONTAINS N rechaza una respuesta que solo tiene enie")
            void containsNButOnlyEnie() {
                assertThat(keys(validate(rosco("N", "CONTAINS"), answers("caña")))).containsExactly(MISMATCH);
            }

            @Test
            @DisplayName("CONTAINS Ñ acepta la letra en el medio")
            void containsEnie() {
                assertThat(validate(rosco("Ñ", "CONTAINS"), answers("araña"))).isEmpty();
            }

            @Test
            @DisplayName("los espacios iniciales no rompen STARTS_WITH")
            void leadingSpaces() {
                assertThat(validate(rosco("A", "STARTS_WITH"), answers("   arbol"))).isEmpty();
            }

            @Test
            @DisplayName("varios desajustes se informan una sola vez")
            void reportedOnce() {
                assertThat(keys(validate(rosco("Z", "STARTS_WITH"), answers("a", "b", "c")))).containsExactly(MISMATCH);
            }

            @Test
            @DisplayName("se informa una respuesta mala entre buenas")
            void oneBad() {
                assertThat(keys(validate(rosco("Z", "STARTS_WITH"), answers("zorro", "zapato", "perro"))))
                        .containsExactly(MISMATCH);
            }

            @Test
            @DisplayName("con letra invalida no se revisa la condicion")
            void invalidLetterSkipsCondition() {
                assertThat(keys(validate(rosco("z", "STARTS_WITH"), answers("perro"))))
                        .containsExactly("item.payload.short_answer.invalid_letter");
            }

            @Test
            @DisplayName("con modo invalido no se revisa la condicion")
            void invalidModeSkipsCondition() {
                assertThat(keys(validate(rosco("Z", "ENDS_WITH"), answers("perro"))))
                        .containsExactly("item.payload.short_answer.invalid_mode");
            }

            @Test
            @DisplayName("la condicion necesita letra y modo")
            void letterAlone() {
                assertThat(validate(MAPPER.createObjectNode().put("letter", "Z"), answers("perro"))).isEmpty();
                assertThat(validate(MAPPER.createObjectNode().put("mode", "CONTAINS"), answers("perro"))).isEmpty();
            }

            @Test
            @DisplayName("las respuestas que no son texto solo se informan como must_be_text")
            void nonTextOnlyOnce() {
                final ObjectNode criterion = MAPPER.createObjectNode();
                criterion.putArray("answers").add(1).add("zorro");
                assertThat(keys(validate(rosco("Z", "STARTS_WITH"), criterion)))
                        .containsExactly("item.criterion.short_answer.answers_must_be_text");
            }

            @Test
            @DisplayName("una respuesta en blanco es blanca y ademas no cumple la letra")
            void blankAndMismatch() {
                assertThat(keys(validate(rosco("Z", "STARTS_WITH"), answers("zorro", " "))))
                        .containsExactly("item.criterion.short_answer.answers_must_not_be_blank", MISMATCH);
            }
        }

        @Test
        @DisplayName("todos los problemas independientes se informan juntos y en orden")
        void accumulates() {
            final ObjectNode payload = rosco("ab", "x");
            final ObjectNode criterion = MAPPER.createObjectNode().put("fuzzy_tolerance", "yes");
            assertThat(keys(validate(payload, criterion))).containsExactly(
                    "item.payload.short_answer.invalid_letter",
                    "item.payload.short_answer.invalid_mode",
                    "item.criterion.short_answer.answers_min_size",
                    "item.criterion.short_answer.fuzzy_tolerance_must_be_boolean");
        }

        @Test
        @DisplayName("un payload NullNode se trata como payload que no es objeto")
        void nullNodePayload() {
            assertThat(keys(validate(NullNode.getInstance(), answers("x"))))
                    .containsExactly("item.payload.short_answer.must_be_object");
        }

        @Test
        @DisplayName("validar no modifica las entradas")
        void inputsUntouched() {
            final ObjectNode payload = rosco("Z", "STARTS_WITH");
            final ObjectNode criterion = answers("perro");
            final JsonNode payloadCopy = payload.deepCopy();
            final JsonNode criterionCopy = criterion.deepCopy();
            validate(payload, criterion);
            assertThat(payload).isEqualTo(payloadCopy);
            assertThat(criterion).isEqualTo(criterionCopy);
        }
    }
}
