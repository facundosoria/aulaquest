package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias para {@link ClozePayloadValidator} (HU40).
 * Cubre las tareas de Taiga:
 * - #2789: Alta valida con huecos de al menos dos subtipos distintos.
 * - #2791: Rechazo cuando los puntajes parciales no suman el total del item.
 * - #2790: Rechazo de subtipo inexistente, senalando el hueco especifico.
 */
@DisplayName("ClozePayloadValidator Unit Tests")
class ClozePayloadValidatorTest {
    @ParameterizedTest
    @ValueSource(strings = {"Completar.", "___", "___ ___ ___"})
    @DisplayName("BAN-08 HU40 - los marcadores deben coincidir con ambos arreglos de dos huecos")
    void rejectsMarkerCountMismatch(final String text) {
        final JsonNode payload = MAPPER.valueToTree(Map.of("text", text,
                "blanks", List.of(Map.of("payload", Map.of()), Map.of("payload", Map.of()))));
        final JsonNode criterion = json("""
                {"total_points":100,"blanks":[
                  {"type":"SHORT_ANSWER","points":50,"criterion":{"answers":["Java"]}},
                  {"type":"SHORT_ANSWER","points":50,"criterion":{"answers":["JVM"]}}]}
                """);
        assertThat(validator.validate(payload, criterion)).contains(
                new PayloadViolation("payload.blanks", "item.payload.cloze.blanks_mismatch"));
    }

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ClozePayloadValidator validator;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        final ObjectProvider<List<PayloadValidator>> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(List.of(
                new MultipleChoicePayloadValidator(),
                new ShortAnswerPayloadValidator(),
                new NumericPayloadValidator(),
                new TrueFalsePayloadValidator()
        ));
        validator = new ClozePayloadValidator(provider);
    }

    private static JsonNode json(final String content) {
        try {
            return MAPPER.readTree(content);
        } catch (final Exception e) {
            throw new IllegalArgumentException("Invalid JSON in test: " + content, e);
        }
    }

    @Test
    @DisplayName("supportedType is CLOZE")
    void supportedType_isCloze() {
        assertEquals(ItemType.CLOZE, validator.supportedType());
    }

    // ---------- #2789: Alta valida con huecos de al menos dos subtipos distintos ----------

    @Nested
    @DisplayName("#2789 - Valid Cloze Items with >= 2 distinct subtypes")
    class ValidClozeTests {

        @Test
        @DisplayName("Valid Cloze item combining MULTIPLE_CHOICE and SHORT_ANSWER is accepted")
        void validate_acceptsValidClozeWithTwoDistinctSubtypes() {
            final JsonNode payload = json("""
                    {
                      "text": "Java runs on the ___ and was invented by ___.",
                      "blanks": [
                        { "payload": { "options": ["JVM", "CLR", "V8"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        {
                          "type": "MULTIPLE_CHOICE",
                          "points": 60.00,
                          "criterion": { "correct_index": 0 }
                        },
                        {
                          "type": "SHORT_ANSWER",
                          "points": 40.00,
                          "criterion": { "answers": ["James Gosling"] }
                        }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertTrue(violations.isEmpty(), "Expected no violations for a valid Cloze item with 2 distinct subtypes");
        }

        @Test
        @DisplayName("HU69 - a multiple choice blank with a negative weight of 5 decimals is accepted; 6 decimals are not")
        void validate_acceptsBlankWeightWithFiveDecimalsAndRejectsSix() {
            final JsonNode payload = json("""
                    {
                      "text": "Java runs on the ___ and was invented by ___.",
                      "blanks": [
                        { "payload": { "options": ["JVM", "CLR", "V8", "JS"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        {
                          "type": "MULTIPLE_CHOICE",
                          "points": 60.00,
                          "criterion": { "weights": [83.33333, 16.66667, -83.33333, 0] }
                        },
                        {
                          "type": "SHORT_ANSWER",
                          "points": 40.00,
                          "criterion": { "answers": ["James Gosling"] }
                        }
                      ]
                    }
                    """);
            assertTrue(validator.validate(payload, criterion).isEmpty());

            final JsonNode tooPrecise = json(criterion.toString().replace("-83.33333", "-83.333333"));
            assertThat(validator.validate(payload, tooPrecise)).contains(new PayloadViolation(
                    "criterion.blanks[0].weights", "item.criterion.multiple_choice.weights_out_of_range"));
        }

        @Test
        @DisplayName("Valid Cloze item combining MULTIPLE_CHOICE, TRUE_FALSE and NUMERIC is accepted")
        void validate_acceptsValidClozeWithThreeDistinctSubtypes() {
            final JsonNode payload = json("""
                    {
                      "text": "Choose: ___. Boolean: ___. Number of bytes in int: ___.",
                      "blanks": [
                        { "payload": { "options": ["Alpha", "Beta"] } },
                        { "payload": {} },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.00, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 30.00, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": 40.00, "criterion": { "expected_value": 4, "tolerance": 0 } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertTrue(violations.isEmpty(), "Expected no violations for a valid Cloze item with 3 distinct subtypes");
        }

        @Test
        @DisplayName("Valid Cloze item with total_points in snake_case is accepted")
        void validate_acceptsValidClozeWithSnakeCaseTotalPoints() {
            final JsonNode payload = json("""
                    {
                      "text": "Constant keyword is ___ and string immutability is ___.",
                      "blanks": [
                        { "payload": { "options": ["final", "var"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 50.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 25.00, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 25.00, "criterion": { "correct_value": true } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertTrue(violations.isEmpty(), "Expected no violations when total_points is written in snake_case");
        }
    }

    // ---------- #2791: Rechazo cuando los puntajes parciales no suman el total del item ----------

    @Nested
    @DisplayName("#2791 - Rejection when partial points do not sum to total")
    class PointsSumValidationTests {

        @Test
        @DisplayName("Rejects when sum of blank points is less than declared totalPoints")
        void validate_rejectsWhenPointsSumIsLessThanTotal() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 40.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_sum_mismatch"));
        }

        @Test
        @DisplayName("Rejects when sum of blank points is greater than declared totalPoints")
        void validate_rejectsWhenPointsSumIsGreaterThanTotal() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_sum_mismatch"));
        }

        @Test
        @DisplayName("Rejects when sum does not match with snake_case total_points")
        void validate_rejectsWhenPointsSumDoesNotMatchWithSnakeCaseTotalPoints() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 50.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 30.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_sum_mismatch"));
        }

        @Test
        @DisplayName("Accepts three 33,33 blanks against total 100 (sum 99,99 within tolerance)")
        void validate_acceptsThreeThirtyThreePointThreeBlanksAgainstTotal100() {
            final JsonNode payload = threeBlanksPayload();
            final JsonNode criterion = threeBlanksCriterion("33.33", "33.33", "33.33", "100.00");

            assertTrue(validator.validate(payload, criterion).isEmpty(),
                    "Expected 33,33 x 3 against total 100 to be accepted");
        }

        @Test
        @DisplayName("Accepts a sum exactly 0,05 away from total_points (boundary)")
        void validate_acceptsSumAtToleranceBoundary() {
            final JsonNode payload = threeBlanksPayload();
            final JsonNode criterion = threeBlanksCriterion("33.33", "33.33", "33.29", "100.00");

            assertTrue(validator.validate(payload, criterion).isEmpty(),
                    "Expected a 0,05 difference to be accepted");
        }

        @Test
        @DisplayName("Rejects a sum 0,06 away from total_points with points_sum_mismatch")
        void validate_rejectsSumJustOutsideTolerance() {
            final JsonNode payload = threeBlanksPayload();
            final JsonNode criterion = threeBlanksCriterion("33.33", "33.33", "33.28", "100.00");

            assertThat(validator.validate(payload, criterion))
                    .containsExactly(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_sum_mismatch"));
        }

        private JsonNode threeBlanksPayload() {
            return json("""
                    {
                      "text": "Choose: ___. Boolean: ___. Number of bytes in int: ___.",
                      "blanks": [
                        { "payload": { "options": ["Alpha", "Beta"] } },
                        { "payload": {} },
                        { "payload": {} }
                      ]
                    }
                    """);
        }

        private JsonNode threeBlanksCriterion(final String p1, final String p2, final String p3, final String total) {
            return json("""
                    {
                      "total_points": %s,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": %s, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": %s, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": %s, "criterion": { "expected_value": 4, "tolerance": 0 } }
                      ]
                    }
                    """.formatted(total, p1, p2, p3));
        }

        @Test
        @DisplayName("Rejects when a blank points is zero or negative")
        void validate_rejectsWhenBlankPointsIsZeroOrNegative() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 100.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 0.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_must_be_positive"));
        }

        @Test
        @DisplayName("Rejects when blank points is not a number")
        void validate_rejectsWhenBlankPointsIsNotANumber() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": "invalid", "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 100.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.points_required"));
        }

        @Test
        @DisplayName("Rejects when totalPoints is missing or not a number")
        void validate_rejectsWhenTotalPointsIsMissing() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 1: ___ and Gap 2: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.total_points", "item.criterion.cloze.total_points_required"));
        }
    }

    // ---------- #2790: Rechazo de subtipo inexistente, senalando el hueco especifico ----------

    @Nested
    @DisplayName("#2790 - Rejection of unknown or unsupported subtype with exact blank index")
    class SubtypeRejectionTests {

        @ParameterizedTest(name = "Invalid subtype {0} at blank index 1 is rejected")
        @ValueSource(strings = {"NON_EXISTENT", "UNKNOWN_SUBTYPE", "ESSAY", ""})
        @DisplayName("Rejects nonexistent subtype pointing directly at criterion.blanks[1].type")
        void validate_rejectsNonexistentSubtypePointingAtBlank(final String invalidType) {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 0: ___ and Gap 1: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.00, "criterion": { "correct_index": 0 } },
                        { "type": "%s", "points": 50.00, "criterion": {} }
                      ]
                    }
                    """.formatted(invalidType));

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks[1].type", "item.criterion.cloze.unsupported_subtype"));
        }

        @Test
        @DisplayName("Rejects nested CLOZE within a blank pointing at criterion.blanks[0].type")
        void validate_rejectsNestedClozePointingAtBlank() {
            final JsonNode payload = json("""
                    {
                      "text": "Nested cloze gap: ___ and normal gap: ___.",
                      "blanks": [
                        { "payload": { "text": "inner text", "blanks": [] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "CLOZE", "points": 50.00, "criterion": { "total_points": 50.0, "blanks": [] } },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": ["test"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks[0].type", "item.criterion.cloze.unsupported_subtype"));
        }

        @Test
        @DisplayName("HU13 - Rechaza un hueco de respuesta abierta aunque su validador este registrado")
        @SuppressWarnings("unchecked")
        void validate_rejectsOpenAnswerBlankEvenWithItsValidatorRegistered() {
            final ObjectProvider<List<PayloadValidator>> withOpenAnswer = mock(ObjectProvider.class);
            when(withOpenAnswer.getObject()).thenReturn(List.of(
                    new ShortAnswerPayloadValidator(), new OpenAnswerPayloadValidator()));
            final ClozePayloadValidator clozeValidator = new ClozePayloadValidator(withOpenAnswer);

            final JsonNode payload = json("""
                    { "text": "Explica ___ y nombra ___.",
                      "blanks": [ { "payload": { "instructions": "Explica" } }, { "payload": {} } ] }
                    """);
            final JsonNode criterion = json("""
                    { "total_points": 100.00,
                      "blanks": [
                        { "type": "OPEN_ANSWER", "points": 50.00, "criterion": {} },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": ["test"] } }
                      ] }
                    """);

            assertThat(clozeValidator.validate(payload, criterion))
                    .contains(new PayloadViolation("criterion.blanks[0].type", "item.criterion.cloze.unsupported_subtype"));
        }

        @Test
        @DisplayName("Rejects subtype without a registered validator pointing at criterion.blanks[1].type")
        void validate_rejectsSubtypeWithoutRegisteredValidator() {
            // Setup a validator provider that does NOT support ORDERING
            @SuppressWarnings("unchecked")
            final ObjectProvider<List<PayloadValidator>> restrictedProvider = mock(ObjectProvider.class);
            when(restrictedProvider.getObject()).thenReturn(List.of(
                    new MultipleChoicePayloadValidator()
            ));
            final ClozePayloadValidator localValidator = new ClozePayloadValidator(restrictedProvider);

            final JsonNode payload = json("""
                    {
                      "text": "Gap 0: ___ and Gap 1: ___.",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } },
                        { "payload": { "items": ["1", "2"] } }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.00, "criterion": { "correct_index": 0 } },
                        { "type": "ORDERING", "points": 50.00, "criterion": { "order": ["1", "2"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = localValidator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks[1].type", "item.criterion.cloze.unsupported_subtype"));
        }
    }

    // ---------- Estructura basica y delegacion de violaciones ----------

    @Nested
    @DisplayName("Structural and Subtype Delegation Tests")
    class StructuralAndDelegationTests {

        @Test
        @DisplayName("Rejects when text is missing or blank")
        void validate_rejectsBlankOrMissingText() {
            final JsonNode payload = json("""
                    {
                      "text": "   ",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 100.00, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("payload.text", "item.payload.cloze.text_required"));
        }

        @Test
        @DisplayName("Rejects when criterion blanks is empty or missing")
        void validate_rejectsEmptyCriterionBlanks() {
            final JsonNode payload = json("""
                    {
                      "text": "Sample text with no blanks",
                      "blanks": []
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": []
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("criterion.blanks", "item.criterion.cloze.blanks_required"));
        }

        @Test
        @DisplayName("Rejects when payload blanks count does not match criterion blanks count")
        void validate_rejectsBlanksCountMismatch() {
            final JsonNode payload = json("""
                    {
                      "text": "Text with mismatch",
                      "blanks": [
                        { "payload": { "options": ["a", "b"] } }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            assertThat(violations)
                    .contains(new PayloadViolation("payload.blanks", "item.payload.cloze.blanks_mismatch"));
        }

        @Test
        @DisplayName("Relocates subtype payload and criterion violations to blank indexed path")
        void validate_relocatesSubtypeViolationsToBlankIndex() {
            final JsonNode payload = json("""
                    {
                      "text": "Gap 0 has too few options: ___ and Gap 1 is missing answers: ___.",
                      "blanks": [
                        { "payload": { "options": ["only-one"] } },
                        { "payload": {} }
                      ]
                    }
                    """);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.00, "criterion": { "correct_index": 0 } },
                        { "type": "SHORT_ANSWER", "points": 50.00, "criterion": { "answers": [] } }
                      ]
                    }
                    """);

            final List<PayloadViolation> violations = validator.validate(payload, criterion);

            // payload.options inside blank 0 becomes payload.blanks[0].options
            assertThat(violations).contains(
                    new PayloadViolation("payload.blanks[0].options", "item.payload.multiple_choice.options_min_size"));
            // criterion.answers inside blank 1 becomes criterion.blanks[1].answers
            assertThat(violations).contains(
                    new PayloadViolation("criterion.blanks[1].answers", "item.criterion.short_answer.answers_min_size"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"CALCULATED", "CALCULATED_SIMPLE", "CALCULATED_MULTIPLE_CHOICE"})
        @DisplayName("Rejects calculated subtype in blank pointing to unsupportedSubtype")
        @SuppressWarnings("unchecked")
        void validate_rejectsCalculatedSubtypeInBlank(final String calculatedType) {
            final ObjectProvider<List<PayloadValidator>> provider = mock(ObjectProvider.class);
            final PayloadValidator mockCalculated = mock(PayloadValidator.class);
            when(mockCalculated.supportedType()).thenReturn(ItemType.valueOf(calculatedType));
            when(provider.getObject()).thenReturn(List.of(
                    new MultipleChoicePayloadValidator(),
                    new ShortAnswerPayloadValidator(),
                    mockCalculated
            ));
            final ClozePayloadValidator clozeValidator = new ClozePayloadValidator(provider);

            final JsonNode payload = json("""
                    {
                      "text": "Gap: ___",
                      "blanks": [
                        { "payload": {} }
                      ]
                    }
                    """);
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.00,
                      "blanks": [
                        { "type": "%s", "points": 100.00, "criterion": {} }
                      ]
                    }
                    """.formatted(calculatedType));

            final List<PayloadViolation> violations = clozeValidator.validate(payload, criterion);
            assertThat(violations).contains(
                    new PayloadViolation("criterion.blanks[0].type", "item.criterion.cloze.unsupported_subtype"));
        }
    }
}

