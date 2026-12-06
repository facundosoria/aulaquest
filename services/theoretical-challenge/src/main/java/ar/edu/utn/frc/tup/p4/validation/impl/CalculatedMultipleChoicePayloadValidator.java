package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.CalculatedDistractorGenerator;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Calculada de opcion multiple (HU38, #3073): la misma definicion que la calculada,
 * mas cuantos distractores generar (de 2 a 5; 3 si no se dice).
 *
 * <pre>
 * payload:   {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"}]}
 * criterion: {"formula": "b * 2", "distractor_count": 3}
 * </pre>
 *
 * <p>Rechaza la pregunta si la formula no da suficientes resultados distintos para
 * armar distractores distintos entre si y del correcto (HU38-CA4, escenario 4): por
 * ejemplo {@code 0*x + 5}, que da siempre lo mismo, o un rango con menos valores
 * posibles que opciones.</p>
 */
@Component
@RequiredArgsConstructor
public final class CalculatedMultipleChoicePayloadValidator implements PayloadValidator {

    /** Campo de la cantidad de distractores. */
    private static final String DISTRACTOR_COUNT = "criterion.distractor_count";

    /** Las reglas comunes de las tres calculadas. */
    private final CalculatedDefinitionRules rules;

    /** Comprueba que haya distractores distintos. */
    private final CalculatedDistractorGenerator distractors;

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED_MULTIPLE_CHOICE;
    }

    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final Optional<CalculatedDefinition> definition = rules.validate(payload, criterion, true, violations);
        if (criterion == null || !criterion.isObject()) {
            return violations;
        }
        if (!hasValidCount(criterion)) {
            violations.add(new PayloadViolation(DISTRACTOR_COUNT,
                    "item.criterion.calculated_multiple_choice.distractor_count_invalid"));
        } else if (definition.isPresent()
                && !distractors.canGenerate(definition.get(), CalculatedDefinition.distractorCountOf(criterion))) {
            violations.add(new PayloadViolation(CalculatedDefinitionRules.FORMULA,
                    "item.criterion.calculated_multiple_choice.distractors_not_distinct"));
        }
        return violations;
    }

    private static boolean hasValidCount(final JsonNode criterion) {
        final JsonNode declared = criterion.path("distractor_count");
        if (declared.isMissingNode() || declared.isNull()) {
            return true;
        }
        return declared.isIntegralNumber() && declared.canConvertToInt()
                && declared.asInt() >= CalculatedDistractorGenerator.MIN_DISTRACTORS
                && declared.asInt() <= CalculatedDistractorGenerator.MAX_DISTRACTORS;
    }
}
