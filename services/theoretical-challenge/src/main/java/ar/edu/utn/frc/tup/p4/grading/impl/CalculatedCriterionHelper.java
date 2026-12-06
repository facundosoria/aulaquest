package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * El resultado correcto de una calculada para el intento que se corrige (HU38, #3098).
 *
 * <p>{@code GradingService} le agrega al {@code criterion} el sorteo guardado del intento
 * en {@code values} (y las opciones en {@code options}). Aca se recalcula la formula con
 * esos mismos valores: no se vuelve a sortear nunca (HU38-CA3).</p>
 */
final class CalculatedCriterionHelper {

    private CalculatedCriterionHelper() {
    }

    /**
     * Recalcula el resultado con el sorteo del intento.
     *
     * @param criterion trae {@code formula} y {@code values}
     * @param evaluator el motor restringido de formulas
     * @return el resultado, o vacio si falta la formula, algun valor, o no da un numero:
     *         un corrector nunca lanza (HU32-CA8)
     */
    static Optional<BigDecimal> expectedValue(final JsonNode criterion, final FormulaEvaluator evaluator) {
        final JsonNode formula = criterion.path("formula");
        final JsonNode values = criterion.path("values");
        if (!formula.isString() || !values.isObject()) {
            return Optional.empty();
        }
        final Map<String, BigDecimal> drawn = new HashMap<>();
        for (final Map.Entry<String, JsonNode> value : values.properties()) {
            if (value.getValue().isNumber()) {
                drawn.put(value.getKey(), value.getValue().decimalValue());
            }
        }
        try {
            return Optional.of(evaluator.result(formula.stringValue(), drawn));
        } catch (IllegalArgumentException notANumber) {
            return Optional.empty();
        }
    }
}
