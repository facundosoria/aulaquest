package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrueFalsePayloadValidatorTest {

    private final TrueFalsePayloadValidator validator = new TrueFalsePayloadValidator();

    private static JsonNode emptyPayload() {
        return JsonNodeFactory.instance.objectNode();
    }

    private static JsonNode correctValue(final boolean value) {
        return JsonNodeFactory.instance.objectNode().put("correct_value", value);
    }

    @Test
    @DisplayName("supportedType is TRUE_FALSE")
    void supportedType_isTrueFalse() {
        assertEquals(ItemType.TRUE_FALSE, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 2 - a boolean correctValue is valid")
    void validate_acceptsABooleanCorrectValue() {
        List<PayloadViolation> violations = validator.validate(emptyPayload(), correctValue(true));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A non-boolean correctValue is rejected pointing at criterion.correct_value")
    void validate_rejectsANonBooleanCorrectValue() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("correct_value", "yes");

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.correct_value", "item.criterion.true_false.correct_value_required"), violations.get(0));
    }

    @Test
    @DisplayName("A payload that is not an object is rejected")
    void validate_rejectsAPayloadThatIsNotAnObject() {
        JsonNode arrayPayload = JsonNodeFactory.instance.arrayNode();

        List<PayloadViolation> violations = validator.validate(arrayPayload, correctValue(true));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("payload", "item.payload.true_false.must_be_object"), violations.get(0));
    }

    @Test
    @DisplayName("A correctValue sent in snake_case (correct_value) is accepted")
    void validate_acceptsSnakeCaseCorrectValue() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("correct_value", true);

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("HU107-CA1 · un piso de penalizacion que no es 0 ni -100 se rechaza en criterion.scoring.floor")
    void validate_rejectsAnInvalidPenaltyFloor() {
        final ObjectNode criterion = JsonNodeFactory.instance.objectNode().put("correct_value", true);
        criterion.putObject("scoring").put("floor", -50);

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertEquals(List.of(new PayloadViolation("criterion.scoring.floor", "item.criterion.scoring.floor_invalid")),
                violations);
    }

    @Test
    @DisplayName("HU107-CA1 · los pisos de penalizacion 0 y -100 se aceptan")
    void validate_acceptsTheDeclaredPenaltyFloors() {
        for (final int floor : new int[] {0, -100}) {
            final ObjectNode criterion = JsonNodeFactory.instance.objectNode().put("correct_value", false);
            criterion.putObject("scoring").put("floor", floor);

            assertTrue(validator.validate(emptyPayload(), criterion).isEmpty(), "floor " + floor);
        }
    }
}

