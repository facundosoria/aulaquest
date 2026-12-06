package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Calculada (HU38, #3071): variables con nombre, rango y tipo en el {@code payload};
 * formula y margen de error en el {@code criterion}.
 *
 * <pre>
 * payload:   {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"}]}
 * criterion: {"formula": "b * 2", "tolerance": 0.01}
 * </pre>
 */
@Component
@RequiredArgsConstructor
public final class CalculatedPayloadValidator implements PayloadValidator {

    /** Las reglas comunes de las tres calculadas. */
    private final CalculatedDefinitionRules rules;

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED;
    }

    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final Optional<CalculatedDefinition> definition = rules.validate(payload, criterion, true, violations);
        rules.validateTolerance(criterion, definition, violations);
        return violations;
    }
}
