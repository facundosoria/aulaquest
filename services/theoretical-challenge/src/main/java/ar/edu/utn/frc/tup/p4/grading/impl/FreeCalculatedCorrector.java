package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Lo comun de las calculadas de respuesta libre (HU38, #3098, #3074, #3101): el alumno
 * responde {@code {"value": n}} y acierta si cae dentro de {@code tolerance} del
 * resultado de la formula con el sorteo de su intento.
 *
 * <p>El margen de error no se reimplementa: se delega en {@link NumericCorrector} de
 * HU37 con el resultado recalculado como {@code expected_value}, asi las dos preguntas
 * numericas se corrigen con exactamente la misma regla.</p>
 */
abstract class FreeCalculatedCorrector implements Corrector {

    /**
     * Margen minimo cuando la tolerancia declarada es 0, para absorber el ruido de punto
     * flotante de exp4j (por ejemplo, {@code 0.1 * 3 = 0.30000000000000004}) sin alterar
     * respuestas exactas ni exigir al alumno una cantidad arbitraria de decimales.
     */
    private static final BigDecimal EPSILON = new BigDecimal("0.000000001");

    /** El margen de error de numerica (HU37). */
    private final NumericCorrector numeric;

    /** El motor restringido de formulas. */
    private final FormulaEvaluator evaluator;

    /**
     * Crea el corrector.
     *
     * @param numericCorrector el corrector de numerica, que aplica el margen
     * @param formulaEvaluator el motor de formulas
     */
    protected FreeCalculatedCorrector(final NumericCorrector numericCorrector, final FormulaEvaluator formulaEvaluator) {
        this.numeric = numericCorrector;
        this.evaluator = formulaEvaluator;
    }

    /**
     * Compara la respuesta contra el resultado del sorteo, dentro del margen.
     *
     * @param criterion trae {@code formula}, {@code tolerance} y el sorteo en {@code values}
     * @param response  trae {@code value}, el numero que respondio el alumno
     * @return 1 si {@code |value - resultado| <= tolerance}, 0 en cualquier otro caso
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (criterion == null || !criterion.isObject()) {
            return BigDecimal.ZERO;
        }
        final Optional<BigDecimal> expected = CalculatedCriterionHelper.expectedValue(criterion, evaluator);
        if (expected.isEmpty()) {
            return BigDecimal.ZERO;
        }
        final ObjectNode withExpected = (ObjectNode) criterion.deepCopy();
        withExpected.put("expected_value", expected.get());
        final JsonNode toleranceNode = criterion.path("tolerance");
        if (toleranceNode.isNumber() && toleranceNode.decimalValue().signum() == 0) {
            withExpected.put("tolerance", EPSILON);
        }
        return numeric.score(withExpected, response);
    }
}
