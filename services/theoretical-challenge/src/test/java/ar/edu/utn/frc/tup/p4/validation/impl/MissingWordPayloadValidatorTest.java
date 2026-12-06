package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MissingWordPayloadValidatorTest {

    private final MissingWordPayloadValidator validator = new MissingWordPayloadValidator();

    @Test
    void validate_acceptsDragInteraction() {
        ObjectNode payload = (ObjectNode) payload("___", gap("a", "b"));
        payload.put("interaction", "drag");

        assertTrue(validator.validate(payload, criterion(0)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"foo\"", "\"\"", "\"DRAG\"", "null", "true", "1", "[]", "{}"})
    void validate_rejectsInvalidInteraction(final String interaction) {
        ObjectNode payload = (ObjectNode) payload("___", gap("a", "b"));
        payload.set("interaction", JsonMapper.builder().build().readTree(interaction));

        assertEquals(List.of(new PayloadViolation("payload.interaction", "item.payload.missing_word.interaction_invalid")),
                validator.validate(payload, criterion(0)));
    }

    @Test
    @DisplayName("TIP-07: rechazar opciones identicas dentro de un hueco")
    void rejectsDuplicateOptions() {
        assertEquals(List.of(new PayloadViolation("payload.gaps", "item.payload.missing_word.options_duplicated")),
                validator.validate(payload("___", gap("Java", "Java")), criterion(0)));
    }

    private static ObjectNode gap(final String... options) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String option : options) {
            array.add(option);
        }
        final ObjectNode gapNode = JsonNodeFactory.instance.objectNode();
        gapNode.set("options", array);
        return gapNode;
    }

    private static JsonNode payload(final String text, final ObjectNode... gaps) {
        final ArrayNode gapsArray = JsonNodeFactory.instance.arrayNode();
        for (final ObjectNode gap : gaps) {
            gapsArray.add(gap);
        }
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("text", text);
        node.set("gaps", gapsArray);
        return node;
    }

    private static JsonNode criterion(final int... correctIndexes) {
        final ArrayNode gapsArray = JsonNodeFactory.instance.arrayNode();
        for (final int index : correctIndexes) {
            gapsArray.add(JsonNodeFactory.instance.objectNode().put("correct_index", index));
        }
        return JsonNodeFactory.instance.objectNode().set("gaps", gapsArray);
    }

    @Test
    @DisplayName("supportedType is MISSING_WORD")
    void supportedType_isMissingWord() {
        assertEquals(ItemType.MISSING_WORD, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 1 - a text with two gaps and a matching criterion is valid")
    void validate_acceptsTwoGapsWithAMatchingCriterion() {
        JsonNode payload = payload("La capital de Francia es ___ y la de Espana es ___.",
                gap("Paris", "Berlin"), gap("Madrid", "Lisboa"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(0, 0));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Escenario 3 - gaps count mismatch between payload and criterion is rejected")
    void validate_rejectsAGapsCountMismatchBetweenPayloadAndCriterion() {
        JsonNode payload = payload("___ ___ ___", gap("a", "b"), gap("c", "d"), gap("e", "f"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(0, 0));

        assertTrue(violations.contains(new PayloadViolation("criterion.gaps", "item.criterion.missing_word.gaps_count_mismatch")));
    }

    @Test
    @DisplayName("A marker count that does not match payload.gaps is rejected")
    void validate_rejectsAMarkerCountThatDoesNotMatchGaps() {
        JsonNode payload = payload("___ ___ ___", gap("a", "b"), gap("c", "d"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(0, 0));

        assertTrue(violations.contains(new PayloadViolation("payload.gaps", "item.payload.missing_word.gaps_marker_mismatch")));
    }

    @Test
    @DisplayName("A blank text is rejected pointing at payload.text")
    void validate_rejectsABlankText() {
        JsonNode payload = payload("   ", gap("a", "b"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(0));

        assertTrue(violations.contains(new PayloadViolation("payload.text", "item.payload.missing_word.text_required")));
    }

    @Test
    @DisplayName("An empty gaps array is rejected pointing at payload.gaps")
    void validate_rejectsAnEmptyGapsArray() {
        JsonNode payload = payload("sin huecos");

        List<PayloadViolation> violations = validator.validate(payload, criterion());

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("payload.gaps", "item.payload.missing_word.gaps_min_size"), violations.get(0));
    }

    @Test
    @DisplayName("A gap with a single option is rejected pointing at payload.gaps")
    void validate_rejectsAGapWithASingleOption() {
        JsonNode payload = payload("___", gap("a"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(0));

        assertTrue(violations.contains(new PayloadViolation("payload.gaps", "item.payload.missing_word.options_min_size")));
    }

    @Test
    @DisplayName("A correctIndex out of range is rejected pointing at criterion.gaps")
    void validate_rejectsACorrectIndexOutOfRange() {
        JsonNode payload = payload("___", gap("a", "b"));

        List<PayloadViolation> violations = validator.validate(payload, criterion(5));

        assertTrue(violations.contains(new PayloadViolation("criterion.gaps", "item.criterion.missing_word.correct_index_out_of_range")));
    }

    @Test
    @DisplayName("A correctIndex sent in snake_case (correct_index) is accepted")
    void validate_acceptsSnakeCaseCorrectIndex() {
        JsonNode payload = payload("___", gap("a", "b"));
        final ArrayNode gapsArray = JsonNodeFactory.instance.arrayNode();
        gapsArray.add(JsonNodeFactory.instance.objectNode().put("correct_index", 1));
        JsonNode criterion = JsonNodeFactory.instance.objectNode().set("gaps", gapsArray);

        List<PayloadViolation> violations = validator.validate(payload, criterion);

        assertTrue(violations.isEmpty());
    }
}

