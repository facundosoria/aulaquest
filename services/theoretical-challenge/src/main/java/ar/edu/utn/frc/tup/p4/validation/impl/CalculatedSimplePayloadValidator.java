package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.CalculatedVariable;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Calculada simple (HU38): la carga rapida, con una sola variable, sin tipo obligatorio
 * (sin tipo se sortea con 2 decimales) y con una formula lineal.
 *
 * <pre>
 * payload:   {"variables": [{"name": "x", "min": 1, "max": 10}]}
 * criterion: {"formula": "3 * x + 2", "tolerance": 0.01}
 * </pre>
 *
 * <p>La linealidad se comprueba evaluando: con 5 puntos repartidos en el rango, la
 * pendiente entre cada par consecutivo tiene que ser la misma. Asi se acepta cualquier
 * forma de escribirla ({@code 2*(x+1)}, {@code x/4 - 3}) sin analizar la expresion.</p>
 */
@Component
@RequiredArgsConstructor
public final class CalculatedSimplePayloadValidator implements PayloadValidator {

    /** Puntos del rango donde se mide la pendiente. */
    private static final int LINEARITY_POINTS = 5;

    /** Diferencia relativa admitida entre pendientes, por el redondeo de punto flotante. */
    private static final double SLOPE_TOLERANCE = 0.00001;

    /** Las reglas comunes de las tres calculadas. */
    private final CalculatedDefinitionRules rules;

    /** Evalua la formula en los puntos de prueba. */
    private final FormulaEvaluator evaluator;

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED_SIMPLE;
    }

    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final JsonNode variables = payload == null ? null : payload.path("variables");
        Optional<CalculatedDefinition> definition = Optional.empty();
        if (variables != null && variables.isArray() && variables.size() > 1) {
            violations.add(new PayloadViolation(CalculatedDefinitionRules.VARIABLES,
                    "item.payload.calculated_simple.single_variable_only"));
        } else {
            definition = rules.validate(payload, criterion, false, violations);
            if (definition.isPresent() && !isLinear(definition.get())) {
                violations.add(new PayloadViolation(CalculatedDefinitionRules.FORMULA,
                        "item.criterion.calculated_simple.formula_not_linear"));
            }
        }
        rules.validateTolerance(criterion, definition, violations);
        return violations;
    }

    /**
     * Si la pendiente es la misma en todo el rango.
     *
     * @param definition la definicion ya validada, con una sola variable
     * @return {@code true} si la formula es de la forma {@code a*x + b}
     */
    private boolean isLinear(final CalculatedDefinition definition) {
        final CalculatedVariable variable = definition.variables().getFirst();
        final double min = variable.min().doubleValue();
        final double max = variable.max().doubleValue();
        final double width = max - min;
        try {
            Double firstSlope = null;
            double previousX = min;
            double previousY = evaluator.evaluate(definition.formula(), Map.of(variable.name(), previousX));
            if (!Double.isFinite(previousY)) {
                return false;
            }
            for (int i = 1; i < LINEARITY_POINTS; i++) {
                final double x = min + (width * i) / (LINEARITY_POINTS - 1.0);
                final double y = evaluator.evaluate(definition.formula(), Map.of(variable.name(), x));
                if (!Double.isFinite(y)) {
                    return false;
                }
                final double slope = (y - previousY) / (x - previousX);
                if (!Double.isFinite(slope)) {
                    return false;
                }
                if (firstSlope == null) {
                    firstSlope = slope;
                } else if (Math.abs(slope - firstSlope) > SLOPE_TOLERANCE * Math.max(1.0, Math.abs(firstSlope))) {
                    return false;
                }
                previousX = x;
                previousY = y;
            }
            return true;
        } catch (IllegalArgumentException | ArithmeticException ex) {
            return false;
        }
    }
}
