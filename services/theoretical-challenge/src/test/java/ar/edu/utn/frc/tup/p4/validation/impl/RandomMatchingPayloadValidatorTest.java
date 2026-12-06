package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RandomMatchingPayloadValidatorTest {

    private final RandomMatchingPayloadValidator validator = new RandomMatchingPayloadValidator();

    @Test
    @DisplayName("supportedType is RANDOM_MATCHING")
    void supportedType_isRandomMatching() {
        assertEquals(ItemType.RANDOM_MATCHING, validator.supportedType());
    }

    @Test
    @DisplayName("Any direct creation attempt is rejected pointing at type")
    void validate_rejectsAnyDirectCreationAttempt() {
        List<PayloadViolation> violations = validator.validate(
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode());

        assertEquals(List.of(new PayloadViolation("type", "item.type.random_matching.generated_not_authored")), violations);
    }
}

