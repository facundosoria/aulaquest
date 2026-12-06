package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.CalculatedVariable;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Las reglas que comparten las tres calculadas (HU38, #3071): variables declaradas en
 * {@code payload.variables} y formula en {@code criterion.formula}.
 *
 * <p>Cada error apunta al campo exacto con su clave i18n, igual que HU12 y HU37. La
 * formula se prueba con valores del rango recien cuando todo lo demas es valido: no
 * tiene sentido evaluar una formula con una variable sin declarar.</p>
 */
@Component
@RequiredArgsConstructor
public class CalculatedDefinitionRules {

    /** Campo de las variables. */
    static final String VARIABLES = "payload.variables";

    /** Campo de la formula. */
    static final String FORMULA = "criterion.formula";

    /** Campo de la tolerancia. */
    static final String TOLERANCE = "criterion.tolerance";

    /** Mas variables no hacen falta para un ejercicio y encarecen cada sorteo. */
    static final int MAX_VARIABLES = 10;

    /** Largo maximo de la formula: acota lo que el servidor parsea por cada alta y sorteo. */
    static final int MAX_FORMULA_LENGTH = 500;

    /** Limite de los rangos: evita desbordes al sortear y resultados que no se pueden leer. */
    private static final BigDecimal MAX_ABS_BOUND = new BigDecimal("1000000000");

    /** Nombre de variable: una letra o guion bajo y despues letras, digitos o guiones bajos. */
    private static final Pattern VALID_NAME = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]*$");

    /** Prefijo de las claves de los errores del payload. */
    private static final String PAYLOAD_KEY = "item.payload.calculated.";

    /** Prefijo de las claves de los errores del criterion. */
    private static final String CRITERION_KEY = "item.criterion.calculated.";

    /** El motor restringido de formulas. */
    private final FormulaEvaluator evaluator;

    /**
     * Valida la definicion completa.
     *
     * @param payload      debe traer {@code variables}
     * @param criterion    debe traer {@code formula}
     * @param typeRequired si cada variable tiene que declarar {@code type}; la calculada
     *                     simple no lo pide y sortea con decimales
     * @param violations   donde se agregan los errores encontrados
     * @return la definicion si es valida, o vacio si hubo algun error
     */
    public Optional<CalculatedDefinition> validate(final JsonNode payload, final JsonNode criterion,
                                                   final boolean typeRequired, final List<PayloadViolation> violations) {
        final int before = violations.size();
        if (payload == null || !payload.isObject()) {
            violations.add(new PayloadViolation("payload", PAYLOAD_KEY + "must_be_object"));
        } else {
            validateVariables(payload, typeRequired, violations);
            if (payload.has("formula")) {
                // El payload lo ve el alumno (HU15): la formula es la clave y va en el criterion.
                violations.add(new PayloadViolation("payload.formula", PAYLOAD_KEY + "formula_must_be_in_criterion"));
            }
        }
        if (criterion == null || !criterion.isObject()) {
            violations.add(new PayloadViolation("criterion", CRITERION_KEY + "must_be_object"));
        } else {
            validateFormula(criterion, violations);
        }
        if (violations.size() > before) {
            return Optional.empty();
        }
        final CalculatedDefinition definition = CalculatedDefinition.of(payload, criterion);
        validateConsistency(definition, violations);
        if (violations.size() == before) {
            validateFiniteInRange(definition, violations);
        }
        return violations.size() == before ? Optional.of(definition) : Optional.empty();
    }

    /**
     * Valida el margen de error de las variantes de respuesta libre sin definicion resuelta.
     *
     * @param criterion  la clave
     * @param violations donde se agregan los errores
     */
    public void validateTolerance(final JsonNode criterion, final List<PayloadViolation> violations) {
        validateTolerance(criterion, Optional.empty(), violations);
    }

    /**
     * Valida el margen de error de las variantes de respuesta libre (el mismo de HU37).
     *
     * <p>Si la formula o sus variables generan resultados con decimales o periodicos,
     * se exige un margen positivo ({@code tolerance > 0}) para que el alumno no tenga
     * que acertar una cantidad arbitraria de decimales.</p>
     *
     * @param criterion  la clave
     * @param definition la definicion de la pregunta si fue valida, o vacio si fallo
     * @param violations donde se agregan los errores
     */
    public void validateTolerance(final JsonNode criterion, final Optional<CalculatedDefinition> definition,
                                  final List<PayloadViolation> violations) {
        if (criterion == null || !criterion.isObject()) {
            return;
        }
        final JsonNode tolerance = criterion.path("tolerance");
        if (!JsonNumbers.isFinite(tolerance)) {
            violations.add(new PayloadViolation(TOLERANCE, CRITERION_KEY + "tolerance_required"));
            return;
        }
        if (tolerance.decimalValue().signum() < 0) {
            violations.add(new PayloadViolation(TOLERANCE, CRITERION_KEY + "tolerance_negative"));
            return;
        }
        if (tolerance.decimalValue().signum() == 0 && definition.isPresent()
                && producesNonIntegers(definition.get())) {
            violations.add(new PayloadViolation(TOLERANCE, CRITERION_KEY + "tolerance_positive_required"));
        }
    }

    /**
     * Si la formula o las variables pueden producir resultados no enteros en el rango.
     *
     * @param definition la definicion de la pregunta
     * @return {@code true} si alguna variable es decimal o alguna muestra da resultado fraccionario
     */
    private boolean producesNonIntegers(final CalculatedDefinition definition) {
        final boolean hasDecimals = definition.variables().stream()
                .anyMatch(v -> v.kind() == CalculatedVariable.Kind.DECIMAL);
        if (hasDecimals) {
            return true;
        }
        for (final Map<String, BigDecimal> sample : definition.samples()) {
            try {
                final BigDecimal result = evaluator.result(definition.formula(), sample);
                if (scaleOf(result) > 0) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
                // Si la formula no es finita, validateFiniteInRange ya reporta su propio error
            }
        }
        return false;
    }

    private void validateVariables(final JsonNode payload, final boolean typeRequired,
                                   final List<PayloadViolation> violations) {
        final JsonNode variables = payload.path("variables");
        if (!variables.isArray() || variables.isEmpty()) {
            violations.add(new PayloadViolation(VARIABLES, PAYLOAD_KEY + "variables_required"));
            return;
        }
        if (variables.size() > MAX_VARIABLES) {
            violations.add(new PayloadViolation(VARIABLES, PAYLOAD_KEY + "too_many_variables"));
            return;
        }
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < variables.size(); i++) {
            final Optional<String> name = validateVariable(variables.get(i), VARIABLES + "[" + i + "]",
                    typeRequired, violations);
            if (name.isPresent() && !names.add(name.get())) {
                violations.add(new PayloadViolation(VARIABLES + "[" + i + "].name", PAYLOAD_KEY + "variable_duplicated"));
            }
        }
    }

    private Optional<String> validateVariable(final JsonNode variable, final String field, final boolean typeRequired,
                                              final List<PayloadViolation> violations) {
        if (!variable.isObject()) {
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_must_be_object"));
            return Optional.empty();
        }
        final Optional<String> name = validateName(variable.path("name"), field + ".name", violations);
        final Optional<CalculatedVariable.Kind> kind = validateKind(variable.path("type"), field + ".type",
                typeRequired, violations);
        validateRange(variable, field, kind.orElse(CalculatedVariable.Kind.DECIMAL), violations);
        return name;
    }

    private Optional<String> validateName(final JsonNode name, final String field,
                                          final List<PayloadViolation> violations) {
        final String text = name.isString() ? name.stringValue().trim() : "";
        if (!VALID_NAME.matcher(text).matches()) {
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_name_invalid"));
            return Optional.empty();
        }
        if (evaluator.isReservedName(text)) {
            // pi, e, sqrt...: la formula los leeria como la constante o la funcion, no como la variable.
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_name_reserved"));
            return Optional.empty();
        }
        return Optional.of(text);
    }

    private static Optional<CalculatedVariable.Kind> validateKind(final JsonNode type, final String field,
                                                                  final boolean typeRequired,
                                                                  final List<PayloadViolation> violations) {
        if (type.isMissingNode() || type.isNull()) {
            if (typeRequired) {
                violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_type_required"));
            }
            return Optional.empty();
        }
        final Optional<CalculatedVariable.Kind> kind = type.isString()
                ? CalculatedVariable.Kind.parse(type.stringValue()) : Optional.empty();
        if (kind.isEmpty()) {
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_type_invalid"));
        }
        return kind;
    }

    /**
     * El rango: numerico, con {@code min < max}, acotado, y con limites que el tipo pueda
     * sortear (enteros para una entera, hasta 2 decimales para una decimal).
     *
     * @param variable   la variable declarada
     * @param field      su ruta en el request, para el error
     * @param kind       su tipo, o decimal si no lo declaro
     * @param violations donde se agregan los errores
     */
    private static void validateRange(final JsonNode variable, final String field, final CalculatedVariable.Kind kind,
                                      final List<PayloadViolation> violations) {
        final JsonNode min = variable.path("min");
        final JsonNode max = variable.path("max");
        if (!JsonNumbers.isFinite(min) || !JsonNumbers.isFinite(max) || min.decimalValue().compareTo(max.decimalValue()) >= 0) {
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_range_invalid"));
            return;
        }
        if (min.decimalValue().abs().compareTo(MAX_ABS_BOUND) > 0 || max.decimalValue().abs().compareTo(MAX_ABS_BOUND) > 0) {
            violations.add(new PayloadViolation(field, PAYLOAD_KEY + "variable_range_too_large"));
            return;
        }
        final int allowedScale = kind == CalculatedVariable.Kind.INTEGER ? 0 : CalculatedVariable.DECIMAL_SCALE;
        if (scaleOf(min.decimalValue()) > allowedScale || scaleOf(max.decimalValue()) > allowedScale) {
            violations.add(new PayloadViolation(field, kind == CalculatedVariable.Kind.INTEGER
                    ? PAYLOAD_KEY + "variable_range_not_integer" : PAYLOAD_KEY + "variable_range_too_precise"));
        }
    }

    private void validateFormula(final JsonNode criterion, final List<PayloadViolation> violations) {
        final JsonNode formula = criterion.path("formula");
        if (!formula.isString() || formula.stringValue().isBlank()) {
            violations.add(new PayloadViolation(FORMULA, CRITERION_KEY + "formula_required"));
        } else if (formula.stringValue().length() > MAX_FORMULA_LENGTH) {
            violations.add(new PayloadViolation(FORMULA, CRITERION_KEY + "formula_too_long"));
        } else if (!evaluator.isValid(formula.stringValue().trim())) {
            violations.add(new PayloadViolation(FORMULA, CRITERION_KEY + "formula_invalid"));
        }
    }

    /**
     * HU38-CA2: la formula solo usa variables declaradas, y toda variable declarada se usa.
     *
     * @param definition la formula y las variables, cada una ya valida por separado
     * @param violations donde se agregan los errores
     */
    private void validateConsistency(final CalculatedDefinition definition, final List<PayloadViolation> violations) {
        final Set<String> used = evaluator.extractVariables(definition.formula());
        final Set<String> declared = new HashSet<>();
        definition.variables().forEach(variable -> declared.add(variable.name()));
        if (!declared.containsAll(used)) {
            violations.add(new PayloadViolation(FORMULA, CRITERION_KEY + "undeclared_variable_in_formula"));
        }
        if (!used.containsAll(declared)) {
            violations.add(new PayloadViolation(VARIABLES, PAYLOAD_KEY + "unused_variable_declared"));
        }
    }

    /**
     * Que la formula de un numero finito en los extremos y en una muestra del rango.
     *
     * @param definition la formula y las variables, ya consistentes entre si
     * @param violations donde se agrega el error
     */
    private void validateFiniteInRange(final CalculatedDefinition definition, final List<PayloadViolation> violations) {
        for (final Map<String, BigDecimal> sample : definition.samples()) {
            try {
                evaluator.result(definition.formula(), sample);
            } catch (IllegalArgumentException notANumber) {
                violations.add(new PayloadViolation(FORMULA, CRITERION_KEY + "formula_not_finite_in_range"));
                return;
            }
        }
    }

    private static int scaleOf(final BigDecimal value) {
        return Math.max(0, value.stripTrailingZeros().scale());
    }
}
