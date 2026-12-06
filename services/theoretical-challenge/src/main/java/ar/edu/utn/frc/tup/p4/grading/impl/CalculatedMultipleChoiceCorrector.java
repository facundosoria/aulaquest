package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Corrige calculada de opcion multiple (HU38, #3099): el alumno elige
 * {@code {"selected_index": i}} entre las opciones que vio, y acierta si esa opcion es el
 * resultado de la formula con el sorteo de su intento.
 *
 * <p>Las opciones son las guardadas con el sorteo, en el orden en que se mostraron:
 * no hay un {@code correct_index} fijo en la clave, porque el orden cambia en cada
 * intento. Tampoco se acepta el numero suelto ({@code {"value": n}}): la pregunta es
 * elegir una opcion, y aceptar un valor dejaria responderla como si fuera libre.</p>
 */
@Component
public final class CalculatedMultipleChoiceCorrector implements Corrector {

    /** El motor restringido de formulas. */
    private final FormulaEvaluator evaluator;

    /**
     * Crea el corrector.
     *
     * @param formulaEvaluator el motor de formulas
     */
    public CalculatedMultipleChoiceCorrector(final FormulaEvaluator formulaEvaluator) {
        this.evaluator = formulaEvaluator;
    }

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED_MULTIPLE_CHOICE;
    }

    /**
     * Compara la opcion elegida contra el resultado del sorteo.
     *
     * @param criterion trae {@code formula}, el sorteo en {@code values} y las opciones en {@code options}
     * @param response  trae {@code selected_index}
     * @return 1 si la opcion elegida es el resultado correcto, 0 en cualquier otro caso
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (criterion == null || !criterion.isObject() || response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final JsonNode options = criterion.path("options");
        final JsonNode selected = response.path("selected_index");
        if (!options.isArray() || !selected.isIntegralNumber() || !selected.canConvertToInt()
                || selected.asInt() < 0 || selected.asInt() >= options.size() || !options.get(selected.asInt()).isNumber()) {
            return BigDecimal.ZERO;
        }
        final Optional<BigDecimal> expected = CalculatedCriterionHelper.expectedValue(criterion, evaluator);
        final BigDecimal chosen = options.get(selected.asInt()).decimalValue();
        return expected.isPresent() && CalculatedDefinition.asOption(expected.get()).compareTo(chosen) == 0
                ? BigDecimal.ONE : BigDecimal.ZERO;
    }
}
