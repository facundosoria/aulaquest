package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** HU38: alta rapida de una calculada simple, con una variable y una formula lineal. */
class CalculatedSimplePayloadValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String ONE_VARIABLE_WITHOUT_TYPE = """
            {"variables": [{"name": "x", "min": 1, "max": 10}]}
            """;

    private final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();

    private final CalculatedSimplePayloadValidator validator =
            new CalculatedSimplePayloadValidator(new CalculatedDefinitionRules(evaluator), evaluator);

    private List<PayloadViolation> validate(final String payload, final String criterion) {
        return validator.validate(MAPPER.readTree(payload), MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("supportedType es CALCULATED_SIMPLE")
    void supportedTypeIsCalculatedSimple() {
        assertThat(validator.supportedType()).isEqualTo(ItemType.CALCULATED_SIMPLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3 * x + 2", "2 * (x + 1)", "x / 4 - 3", "x", "-x + 7", "x / 3"})
    @DisplayName("HU38 extra: una sola variable sin tipo y una formula lineal se aceptan")
    void aLinearFormulaWithoutTypeIsAccepted(final String formula) {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"" + formula + "\", \"tolerance\": 0.01}"))
                .isEmpty();
    }

    @Test
    @DisplayName("HU38 review: formulas lineales con division como x/3 en [1,2] no se rechazan por redondeo")
    void linearFormulaWithDivisionIsAccepted() {
        final String rangeOneToTwo = """
                {"variables": [{"name": "x", "min": 1, "max": 2}]}
                """;
        assertThat(validate(rangeOneToTwo, "{\"formula\": \"x / 3\", \"tolerance\": 0.01}"))
                .isEmpty();
    }

    @Test
    @DisplayName("HU38 review: formula con polo en punto no muestreado (1 / (x - 5.5)) da 400 y no 500")
    void formulaWithPoleInLinearityCheckReturns400() {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"1 / (x - 5.5)\", \"tolerance\": 0.01}"))
                .containsExactly(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated_simple.formula_not_linear"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"x ^ 2", "sqrt(x)", "abs(x - 5)", "1 / x", "sin(x)"})
    @DisplayName("HU38: una formula que no es lineal se rechaza en criterion.formula")
    void aNonLinearFormulaIsRejected(final String formula) {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"" + formula + "\", \"tolerance\": 0.01}"))
                .containsExactly(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated_simple.formula_not_linear"));
    }

    @Test
    @DisplayName("HU38: mas de una variable se rechaza en payload.variables")
    void moreThanOneVariableIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 10}, {"name": "y", "min": 1, "max": 10}]}
                """, "{\"formula\": \"x + y\", \"tolerance\": 0}"))
                .containsExactly(new PayloadViolation("payload.variables",
                        "item.payload.calculated_simple.single_variable_only"));
    }

    @Test
    @DisplayName("HU38-CA2: tambien la simple rechaza una variable no declarada")
    void anUndeclaredVariableIsRejected() {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"x + y\", \"tolerance\": 0}"))
                .containsExactly(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated.undeclared_variable_in_formula"));
    }

    @Test
    @DisplayName("HU38: el tipo es opcional pero, si viene, tiene que ser uno conocido")
    void aDeclaredTypeMustBeKnown() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "TEXT"}]}
                """, "{\"formula\": \"x\", \"tolerance\": 0}"))
                .containsExactly(new PayloadViolation("payload.variables[0].type",
                        "item.payload.calculated.variable_type_invalid"));
    }

    @Test
    @DisplayName("HU38 review: la calculada simple sortea con decimales, por lo que tolerancia 0 se rechaza")
    void toleranceZeroIsRejectedBecauseVariablesAreDecimal() {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"3 * x + 2\", \"tolerance\": 0}"))
                .containsExactly(new PayloadViolation("criterion.tolerance",
                        "item.criterion.calculated.tolerance_positive_required"));
    }

    @Test
    @DisplayName("HU38: el margen de error sigue siendo obligatorio")
    void theToleranceIsRequired() {
        assertThat(validate(ONE_VARIABLE_WITHOUT_TYPE, "{\"formula\": \"x\"}"))
                .containsExactly(new PayloadViolation("criterion.tolerance",
                        "item.criterion.calculated.tolerance_required"));
    }

    private static final PayloadViolation NOT_LINEAR = new PayloadViolation("criterion.formula",
            "item.criterion.calculated_simple.formula_not_linear");

    /**
     * La comprobacion de linealidad desconfia de un evaluador que devuelva un valor no finito, aunque el
     * evaluador real nunca lo haga (tira IllegalArgumentException). Se usa un evaluador simulado solo en
     * el validador; las reglas comunes siguen con el real.
     */
    private List<PayloadViolation> validateWithLinearityResults(final Double first, final Double... rest) {
        final FormulaEvaluator scripted = mock(FormulaEvaluator.class);
        when(scripted.evaluate(any(), anyMap())).thenReturn(first, rest);
        final CalculatedSimplePayloadValidator scriptedValidator =
                new CalculatedSimplePayloadValidator(new CalculatedDefinitionRules(evaluator), scripted);
        return scriptedValidator.validate(MAPPER.readTree(ONE_VARIABLE_WITHOUT_TYPE),
                MAPPER.readTree("{\"formula\": \"x\", \"tolerance\": 0.01}"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: un primer valor no finito en el rango se rechaza como no lineal")
    void aNonFiniteFirstValueIsNotLinear() {
        assertThat(validateWithLinearityResults(Double.NaN)).containsExactly(NOT_LINEAR);
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: un valor no finito en un punto intermedio se rechaza como no lineal")
    void aNonFiniteIntermediateValueIsNotLinear() {
        assertThat(validateWithLinearityResults(1.0, Double.POSITIVE_INFINITY)).containsExactly(NOT_LINEAR);
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: una pendiente que desborda (valores finitos) se rechaza como no lineal")
    void anOverflowingSlopeIsNotLinear() {
        assertThat(validateWithLinearityResults(-Double.MAX_VALUE, Double.MAX_VALUE)).containsExactly(NOT_LINEAR);
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: con valores simulados lineales el validador acepta la formula")
    void scriptedLinearValuesAreAccepted() {
        assertThat(validateWithLinearityResults(1.0, 2.0, 3.0, 4.0, 5.0)).isEmpty();
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: variables que no es una lista no dispara single_variable_only y lo informan las reglas comunes")
    void variablesThatAreNotAListAreLeftToTheCommonRules() {
        final List<PayloadViolation> violations =
                validate("{\"variables\": {\"name\": \"x\", \"min\": 1, \"max\": 10}}", "{\"formula\": \"x\", \"tolerance\": 0.01}");

        assertThat(violations).containsExactly(new PayloadViolation(CalculatedDefinitionRules.VARIABLES,
                "item.payload.calculated.variables_required"));
    }
}
