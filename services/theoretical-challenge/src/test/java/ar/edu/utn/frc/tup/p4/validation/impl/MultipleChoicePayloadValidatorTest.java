package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultipleChoicePayloadValidatorTest {
    @Test
    @DisplayName("BAN-05 HU12 - rechazar indices fraccionarios y enteros fuera de rango")
    void rejectsNonIntegralOrOverflowingCorrectIndex() {
        for (final String index : new String[] {"0.9", "-0.5", "0.0", "1e0", "2147483648", "-2147483649", "2147483647"}) {
            assertTrue(!validator.validate(options("a", "b"), MAPPER.readTree("{\"correct_index\":" + index + "}")).isEmpty(), index);
        }
    }

    private static final JsonMapper MAPPER = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private final MultipleChoicePayloadValidator validator = new MultipleChoicePayloadValidator();

    private static JsonNode options(final String... values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String value : values) {
            array.add(value);
        }
        return JsonNodeFactory.instance.objectNode().set("options", array);
    }

    private static JsonNode correctIndex(final int index) {
        return JsonNodeFactory.instance.objectNode().put("correct_index", index);
    }

    @Test
    @DisplayName("supportedType is MULTIPLE_CHOICE")
    void supportedType_isMultipleChoice() {
        assertEquals(ItemType.MULTIPLE_CHOICE, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 1 - four options and a declared correct one is valid")
    void validate_acceptsFourOptionsWithADeclaredCorrectOne() {
        List<PayloadViolation> violations = validator.validate(options("a", "b", "c", "d"), correctIndex(2));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Escenario 3 - a single option is rejected pointing at payload.options")
    void validate_rejectsASingleOption() {
        List<PayloadViolation> violations = validator.validate(options("a"), correctIndex(0));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_min_size"), violations.get(0));
    }

    @Test
    @DisplayName("A missing correctIndex is rejected pointing at criterion.correct_index")
    void validate_rejectsAMissingCorrectIndex() {
        JsonNode emptyCriterion = JsonNodeFactory.instance.objectNode();

        List<PayloadViolation> violations = validator.validate(options("a", "b"), emptyCriterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.correct_index", "item.criterion.multiple_choice.correct_index_required"), violations.get(0));
    }

    @Test
    @DisplayName("Escenario 4 - a correctIndex that does not exist among the options is rejected")
    void validate_rejectsACorrectIndexOutOfRange() {
        List<PayloadViolation> violations = validator.validate(options("a", "b"), correctIndex(5));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.correct_index", "item.criterion.multiple_choice.correct_index_out_of_range"), violations.get(0));
    }

    @Test
    @DisplayName("A correctIndex sent in snake_case (correct_index) is accepted")
    void validate_acceptsSnakeCaseCorrectIndex() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("correct_index", 1);

        List<PayloadViolation> violations = validator.validate(options("a", "b"), criterion);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Duplicate options are rejected pointing at payload.options")
    void validate_rejectsDuplicateOptions() {
        List<PayloadViolation> violations = validator.validate(options("a", "a", "b"), correctIndex(0));

        assertTrue(violations.contains(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_duplicated")));
    }

    @Test
    @DisplayName("Options that are objects instead of text are rejected pointing at payload.options")
    void validate_rejectsNonTextOptions() {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        array.add(JsonNodeFactory.instance.objectNode().put("id", "a"));
        array.add(JsonNodeFactory.instance.objectNode().put("id", "b"));
        final JsonNode payload = JsonNodeFactory.instance.objectNode().set("options", array);

        List<PayloadViolation> violations = validator.validate(payload, correctIndex(0));

        assertTrue(violations.contains(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_must_be_text")));
    }

    // --- scoring --------------------------------------------------------------------

    private List<PayloadViolation> validateCriterion(final String criterion) {
        return validator.validate(options("a", "b", "c", "d", "e"), MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("WEIGHTED - right options adding up to 100 and wrong ones adding up to -200 is valid")
    void validate_weightedWithLargePenaltiesIsValid() {
        assertTrue(validateCriterion("{\"correct_index\":0,\"weights\":[50,50,-70,-70,-60],"
                + "\"scoring\":{\"mode\":\"WEIGHTED\",\"floor\":-100}}").isEmpty());
    }

    @Test
    @DisplayName("WEIGHTED - right options that do not add up to 100 are rejected pointing at criterion.weights")
    void validate_weightedRightOptionsMustAddUpToAHundred() {
        final List<PayloadViolation> violations = validateCriterion("{\"correct_index\":0,\"weights\":[60,60,-20,0,0],"
                + "\"scoring\":{\"mode\":\"WEIGHTED\"}}");

        assertEquals(List.of(new PayloadViolation("criterion.weights",
                "item.criterion.multiple_choice.positive_weights_must_sum_100")), violations);
    }

    @Test
    @DisplayName("WEIGHTED - one weight per option, each between -100 and 100")
    void validate_weightedWeightsShapeAndRange() {
        assertEquals("item.criterion.multiple_choice.weights_count_mismatch", validateCriterion(
                "{\"correct_index\":0,\"weights\":[100],\"scoring\":{\"mode\":\"WEIGHTED\"}}").get(0).messageKey());
        assertEquals("item.criterion.multiple_choice.weights_out_of_range", validateCriterion(
                "{\"correct_index\":0,\"weights\":[100,-150,0,0,0],\"scoring\":{\"mode\":\"WEIGHTED\"}}")
                .get(0).messageKey());
    }

    @Test
    @DisplayName("ALL_OR_NOTHING and PARTIAL_WRONG_CANCELS need their right options in correctIndexes")
    void validate_markedModesNeedCorrectIndexes() {
        assertTrue(validateCriterion("{\"correct_index\":0,\"correct_indexes\":[0,3],"
                + "\"scoring\":{\"mode\":\"ALL_OR_NOTHING\",\"floor\":-100}}").isEmpty());
        assertEquals("item.criterion.multiple_choice.correct_indexes_required", validateCriterion(
                "{\"correct_index\":0,\"scoring\":{\"mode\":\"PARTIAL_WRONG_CANCELS\"}}").get(0).messageKey());
        assertEquals("item.criterion.multiple_choice.correct_indexes_out_of_range", validateCriterion(
                "{\"correct_index\":0,\"correct_indexes\":[0,9],\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}")
                .get(0).messageKey());
    }

    @Test
    @DisplayName("An unknown mode or a floor other than 0 and -100 is rejected")
    void validate_unknownModeAndInvalidFloor() {
        assertEquals("item.criterion.multiple_choice.scoring_mode_invalid", validateCriterion(
                "{\"correct_index\":0,\"scoring\":{\"mode\":\"BEST_OF\"}}").get(0).messageKey());
        assertEquals("item.criterion.scoring.floor_invalid", validateCriterion(
                "{\"correct_index\":0,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-50}}").get(0).messageKey());
    }

    @Test
    @DisplayName("The mode only matches its exact contract name: lowercase or padded variants are unknown")
    void validate_modeIsMatchedExactly() {
        for (final String variant : new String[] {"weighted", "Weighted", " WEIGHTED", "all_or_nothing"}) {
            assertEquals("item.criterion.multiple_choice.scoring_mode_invalid", validateCriterion(
                    "{\"correct_index\":0,\"scoring\":{\"mode\":\"" + variant + "\"}}")
                    .get(0).messageKey(), variant);
        }
    }

    // --- HU69: pesos sin scoring ------------------------------------------------------

    private static JsonNode weights(final Integer... values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final Integer value : values) {
            if (value == null) {
                array.addNull();
            } else {
                array.add(value);
            }
        }
        return JsonNodeFactory.instance.objectNode().set("weights", array);
    }

    @Test
    @DisplayName("HU69 - decimal weights: 33,33333 in three right options sums 99,99999 and is accepted")
    void validate_acceptsDecimalWeightsWithinTolerance() {
        assertTrue(validator.validate(options("a", "b", "c", "d"), MAPPER.readTree("{\"weights\":[33.33333,33.33333,33.33333,0]}"))
                .isEmpty());
        assertTrue(validator.validate(options("a", "b"), MAPPER.readTree("{\"weights\":[50,50]}")).isEmpty());
        assertTrue(validateCriterion("{\"weights\":[33.33,33.33,33.34,0,-100]}").isEmpty());
        assertTrue(validateCriterion("{\"weights\":[83.33333,16.66667,-83.33333,0,0]}").isEmpty());
    }

    @Test
    @DisplayName("HU69 - three 33,33 sum 99,99 and are accepted; the 0,05 tolerance edge: 99,94 rejected, 99,95 and 100,05 accepted")
    void validate_positiveSumToleranceBoundary() {
        assertTrue(validateCriterion("{\"weights\":[33.33,33.33,33.33,0,0]}").isEmpty());
        assertEquals("item.criterion.multiple_choice.positive_weights_must_sum_100", validateCriterion(
                "{\"weights\":[33.31,33.31,33.32,0,0]}").get(0).messageKey());
        assertTrue(validateCriterion("{\"weights\":[33.32,33.32,33.31,0,0]}").isEmpty());
        assertTrue(validateCriterion("{\"weights\":[33.35,33.35,33.35,0,0]}").isEmpty());
        assertEquals("item.criterion.multiple_choice.positive_weights_must_sum_100", validateCriterion(
                "{\"weights\":[33.35,33.35,33.36,0,0]}").get(0).messageKey());
    }

    @Test
    @DisplayName("HU69 - a weight with more than 5 decimals is out of range, also when negative")
    void validate_rejectsWeightWithMoreThanFiveDecimals() {
        assertEquals("item.criterion.multiple_choice.weights_out_of_range", validateCriterion(
                "{\"weights\":[33.333333,33.33333,33.33334,0,0]}").get(0).messageKey());
        assertEquals("item.criterion.multiple_choice.weights_out_of_range", validateCriterion(
                "{\"weights\":[100,0,0,0,-83.333333]}").get(0).messageKey());
    }

    @Test
    @DisplayName("HU69 - a negative weight with 5 decimals, like -83,33333, is accepted")
    void validate_acceptsNegativeWeightWithFiveDecimals() {
        assertTrue(validateCriterion("{\"weights\":[100,0,0,0,-83.33333],\"scoring\":{\"mode\":\"WEIGHTED\",\"floor\":-100}}")
                .isEmpty());
    }

    @Test
    @DisplayName("HU69 - positive weights summing 99,90 are outside the 0,05 tolerance")
    void validate_rejectsPositiveSumOutsideTolerance() {
        assertEquals("item.criterion.multiple_choice.positive_weights_must_sum_100", validateCriterion(
                "{\"weights\":[33.30,33.30,33.30,0,0]}").get(0).messageKey());
    }

    @Test
    @DisplayName("HU69 - accepts valid weights where positives sum 100")
    void validate_acceptsValidWeights() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b", "c", "d"),
                weights(50, 50, -100, -100));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU69 - rejects weights when count does not match options count")
    void validate_rejectsWeightsCountMismatch() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b", "c", "d"),
                weights(50, 50, -100));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.weights_count_mismatch"), violations.get(0));
    }

    @Test
    @DisplayName("HU69 - rejects weights when positive weights do not sum 100")
    void validate_rejectsPositiveWeightsNotSumming100() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b", "c"),
                weights(50, 40, -10));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.positive_weights_must_sum_100"), violations.get(0));
    }

    @Test
    @DisplayName("HU69 - rejects weights when no positive weight exists")
    void validate_rejectsNoPositiveWeights() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b"),
                weights(0, -50));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.positive_weights_must_sum_100"), violations.get(0));
    }

    @Test
    @DisplayName("HU69 - rejects weights when any weight is outside -100 to 100")
    void validate_rejectsWeightOutOfRange() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b"),
                weights(101, -1));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.weights_out_of_range"), violations.get(0));
    }

    @Test
    @DisplayName("HU69 - rejects weights when a weight is null or non-integer")
    void validate_rejectsNonIntegerWeight() {
        List<PayloadViolation> violations = validator.validate(
                options("a", "b"),
                weights(100, null));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.weights_out_of_range"), violations.get(0));
    }

    @Test
    @DisplayName("HU69 - rejects weights when weights is not an array")
    void validate_rejectsWeightsNotAnArray() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("weights", "not-an-array");

        List<PayloadViolation> violations = validator.validate(options("a", "b"), criterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.weights", "item.criterion.multiple_choice.weights_must_be_array"), violations.get(0));
    }
}

