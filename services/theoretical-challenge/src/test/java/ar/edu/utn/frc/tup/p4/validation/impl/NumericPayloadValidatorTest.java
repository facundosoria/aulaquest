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

class NumericPayloadValidatorTest {

    private final NumericPayloadValidator validator = new NumericPayloadValidator();

    private static JsonNode emptyPayload() {
        return JsonNodeFactory.instance.objectNode();
    }

    private static JsonNode criterion(final double expectedValue, final double tolerance) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("expected_value", expectedValue);
        node.put("tolerance", tolerance);
        return node;
    }

    @Test
    @DisplayName("supportedType is NUMERIC")
    void supportedType_isNumeric() {
        assertEquals(ItemType.NUMERIC, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 1 - expectedValue and a non-negative tolerance are accepted")
    void validate_acceptsExpectedValueAndNonNegativeTolerance() {
        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion(10, 0.5));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A tolerance of zero is accepted")
    void validate_acceptsAToleranceOfZero() {
        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion(10, 0));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Escenario 3 - a negative tolerance is rejected pointing at criterion.tolerance")
    void validate_rejectsANegativeTolerance() {
        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion(10, -0.1));

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.tolerance", "item.criterion.numeric.tolerance_negative"), violations.get(0));
    }

    @Test
    @DisplayName("A missing expectedValue is rejected pointing at criterion.expected_value")
    void validate_rejectsAMissingExpectedValue() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("tolerance", 0.5);

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.expected_value", "item.criterion.numeric.expected_value_required"), violations.get(0));
    }

    @Test
    @DisplayName("A missing tolerance is rejected pointing at criterion.tolerance")
    void validate_rejectsAMissingTolerance() {
        JsonNode criterion = JsonNodeFactory.instance.objectNode().put("expected_value", 10);

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertEquals(1, violations.size());
        assertEquals(new PayloadViolation("criterion.tolerance", "item.criterion.numeric.tolerance_required"), violations.get(0));
    }

    @Test
    @DisplayName("An expectedValue sent in snake_case (expected_value) is accepted")
    void validate_acceptsSnakeCaseExpectedValue() {
        final ObjectNode criterion = JsonNodeFactory.instance.objectNode();
        criterion.put("expected_value", 10);
        criterion.put("tolerance", 0.5);

        List<PayloadViolation> violations = validator.validate(emptyPayload(), criterion);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A payload that is not an object is rejected")
    void validate_rejectsAPayloadThatIsNotAnObject() {
        List<PayloadViolation> violations = validator.validate(JsonNodeFactory.instance.arrayNode(), criterion(10, 0.5));

        assertTrue(violations.contains(new PayloadViolation("payload", "item.payload.numeric.must_be_object")));
    }
}

