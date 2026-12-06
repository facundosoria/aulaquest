package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeRequest;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * La regla repetida de una insignia que apunta a un nodo: cuenta el nodo y también el criterio.
 */
class BadgeRuleValidatorTest {

    private static final UUID NODE = UUID.randomUUID();

    /** Para la regla repetida no hace falta leer parámetros del curso. */
    private final BadgeRuleValidator validator = new BadgeRuleValidator(null);

    @Test
    @DisplayName("el mismo nodo con otro criterio no es una regla repetida")
    void sameNodeWithAnotherCriterionIsNotARepeatedRule() {
        BadgeEntity existing = existing(BadgeCriterion.SPECIFIC_MANDATORY_NODE, NODE);
        BadgeRequest request = request(BadgeType.PER_NODE, BadgeCriterion.NODE_NO_RETRIES, NODE);

        assertNull(validator.repeatedRule(new BadgeEntity(), List.of(existing), request, true));
    }

    @Test
    @DisplayName("el mismo nodo con el mismo criterio sí es una regla repetida")
    void sameNodeWithTheSameCriterionIsARepeatedRule() {
        BadgeEntity existing = existing(BadgeCriterion.SPECIFIC_MANDATORY_NODE, NODE);
        BadgeRequest request = request(BadgeType.CROSS_CUTTING, BadgeCriterion.SPECIFIC_MANDATORY_NODE, NODE);

        assertSame(existing, validator.repeatedRule(new BadgeEntity(), List.of(existing), request, true));
    }

    @Test
    @DisplayName("otro nodo con el mismo criterio no es una regla repetida")
    void anotherNodeIsNotARepeatedRule() {
        BadgeEntity existing = existing(BadgeCriterion.SPECIFIC_MANDATORY_NODE, NODE);
        BadgeRequest request = request(BadgeType.CROSS_CUTTING, BadgeCriterion.SPECIFIC_MANDATORY_NODE,
                UUID.randomUUID());

        assertNull(validator.repeatedRule(new BadgeEntity(), List.of(existing), request, true));
    }

    private static BadgeEntity existing(BadgeCriterion criterion, UUID nodeId) {
        BadgeEntity badge = new BadgeEntity();
        ReflectionTestUtils.setField(badge, "id", UUID.randomUUID());
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setCriterion(criterion);
        badge.setNodeId(nodeId);
        return badge;
    }

    private static BadgeRequest request(BadgeType type, BadgeCriterion criterion, UUID nodeId) {
        return new BadgeRequest("Nueva", null, type, criterion, null, nodeId, "GENERIC_STAR", null);
    }
}
