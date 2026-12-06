package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU38: alta de una calculada. La formula va en el criterion (es la clave) y las
 * variables en el payload.
 */
class CalculatedPayloadValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String TWO_INTEGERS = """
            {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                           {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
            """;

    private final CalculatedPayloadValidator validator =
            new CalculatedPayloadValidator(new CalculatedDefinitionRules(new Exp4jFormulaEvaluator()));

    private List<PayloadViolation> validate(final String payload, final String criterion) {
        return validator.validate(json(payload), json(criterion));
    }

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static PayloadViolation violation(final String field, final String key) {
        return new PayloadViolation(field, key);
    }

    @Test
    @DisplayName("supportedType es CALCULATED")
    void supportedTypeIsCalculated() {
        assertThat(validator.supportedType()).isEqualTo(ItemType.CALCULATED);
    }

    @Test
    @DisplayName("HU38-CA1, escenario 1: x en [1,10] con x * 2 se acepta")
    void aValidCalculatedIsAccepted() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]}
                """, """
                {"formula": "x * 2", "tolerance": 0}
                """)).isEmpty();
    }

    @Test
    @DisplayName("HU38-CA1: dos variables decimales y funciones matematicas se aceptan")
    void decimalsAndFunctionsAreAccepted() {
        assertThat(validate("""
                {"variables": [{"name": "r", "min": 0.5, "max": 3.25, "type": "DECIMAL"}]}
                """, """
                {"formula": "pi * r ^ 2", "tolerance": 0.01}
                """)).isEmpty();
    }

    @Test
    @DisplayName("HU38-CA2, escenario 2: una variable no declarada en la formula es 400 en criterion.formula")
    void anUndeclaredVariableIsRejectedOnTheFormula() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]}
                """, """
                {"formula": "x * y", "tolerance": 0}
                """)).containsExactly(
                violation("criterion.formula", "item.criterion.calculated.undeclared_variable_in_formula"));
    }

    @Test
    @DisplayName("HU38: una variable declarada que la formula no usa se rechaza en payload.variables")
    void anUnusedVariableIsRejected() {
        assertThat(validate(TWO_INTEGERS, """
                {"formula": "b * 2", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables", "item.payload.calculated.unused_variable_declared"));
    }

    @ParameterizedTest
    @CsvSource({"5, 5", "10, 1"})
    @DisplayName("HU38: un rango con min >= max se rechaza en la variable exacta")
    void anInvalidRangeIsRejected(final int min, final int max) {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": %d, "max": %d, "type": "INTEGER"}]}
                """.formatted(min, max), """
                {"formula": "x", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0]", "item.payload.calculated.variable_range_invalid"));
    }

    @Test
    @DisplayName("HU38: una entera con limites no enteros se rechaza (no habria entero que sortear en [1.2, 1.8])")
    void anIntegerWithNonIntegerBoundsIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1.2, "max": 1.8, "type": "INTEGER"}]}
                """, """
                {"formula": "x", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0]", "item.payload.calculated.variable_range_not_integer"));
    }

    @Test
    @DisplayName("HU38: una decimal con mas de 2 decimales en el rango se rechaza")
    void aDecimalWithTooManyDecimalsIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 0.001, "max": 0.009, "type": "DECIMAL"}]}
                """, """
                {"formula": "x", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0]", "item.payload.calculated.variable_range_too_precise"));
    }

    @Test
    @DisplayName("HU38: un rango enorme se rechaza antes de sortear")
    void aHugeRangeIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 1e12, "type": "INTEGER"}]}
                """, """
                {"formula": "x", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0]", "item.payload.calculated.variable_range_too_large"));
    }

    @Test
    @DisplayName("HU38: en la calculada el tipo es obligatorio y solo INTEGER o DECIMAL")
    void theTypeIsRequiredAndKnown() {
        assertThat(validate("""
                {"variables": [{"name": "a", "min": 1, "max": 10},
                               {"name": "b", "min": 1, "max": 10, "type": "COMPLEX"}]}
                """, """
                {"formula": "a + b", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0].type", "item.payload.calculated.variable_type_required"),
                violation("payload.variables[1].type", "item.payload.calculated.variable_type_invalid"));
    }

    @Test
    @DisplayName("HU38: el tipo solo se reconoce con su nombre exacto; minusculas o espacios son desconocidos")
    void theTypeIsMatchedExactly() {
        assertThat(validate("""
                {"variables": [{"name": "a", "min": 1, "max": 10, "type": "integer"},
                               {"name": "b", "min": 1, "max": 10, "type": " DECIMAL "}]}
                """, """
                {"formula": "a + b", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0].type", "item.payload.calculated.variable_type_invalid"),
                violation("payload.variables[1].type", "item.payload.calculated.variable_type_invalid"));
    }

    @Test
    @DisplayName("HU38: nombres invalidos, reservados o repetidos se rechazan en su nombre")
    void badNamesAreRejected() {
        assertThat(validate("""
                {"variables": [{"name": "1x", "min": 1, "max": 10, "type": "INTEGER"},
                               {"name": "pi", "min": 1, "max": 10, "type": "INTEGER"},
                               {"name": "a", "min": 1, "max": 10, "type": "INTEGER"},
                               {"name": "a", "min": 1, "max": 10, "type": "INTEGER"}]}
                """, """
                {"formula": "a", "tolerance": 0}
                """)).containsExactly(
                violation("payload.variables[0].name", "item.payload.calculated.variable_name_invalid"),
                violation("payload.variables[1].name", "item.payload.calculated.variable_name_reserved"),
                violation("payload.variables[3].name", "item.payload.calculated.variable_duplicated"));
    }

    @Test
    @DisplayName("HU38: sin variables, o con demasiadas, se rechaza")
    void variablesAreRequiredAndBounded() {
        assertThat(validate("{\"variables\": []}", "{\"formula\": \"2\", \"tolerance\": 0}"))
                .containsExactly(violation("payload.variables", "item.payload.calculated.variables_required"));

        final StringBuilder many = new StringBuilder("{\"variables\": [");
        for (int i = 0; i <= CalculatedDefinitionRules.MAX_VARIABLES; i++) {
            many.append(i == 0 ? "" : ",").append("{\"name\": \"v").append(i)
                    .append("\", \"min\": 1, \"max\": 2, \"type\": \"INTEGER\"}");
        }
        assertThat(validate(many.append("]}").toString(), "{\"formula\": \"v0\", \"tolerance\": 0}"))
                .containsExactly(violation("payload.variables", "item.payload.calculated.too_many_variables"));
    }

    @Test
    @DisplayName("HU38: la formula es obligatoria, acotada y con sintaxis valida")
    void theFormulaIsRequiredBoundedAndValid() {
        assertThat(validate(TWO_INTEGERS, "{\"tolerance\": 0}"))
                .containsExactly(violation("criterion.formula", "item.criterion.calculated.formula_required"));
        assertThat(validate(TWO_INTEGERS, "{\"formula\": \"b * (h +\", \"tolerance\": 0}"))
                .containsExactly(violation("criterion.formula", "item.criterion.calculated.formula_invalid"));
        assertThat(validate(TWO_INTEGERS, "{\"formula\": \"b + h" + " + b".repeat(200) + "\", \"tolerance\": 0}"))
                .containsExactly(violation("criterion.formula", "item.criterion.calculated.formula_too_long"));
    }

    @Test
    @DisplayName("HU38 seguridad: un operador fuera de la whitelist se rechaza como formula invalida")
    void anOperatorOutsideTheWhitelistIsRejected() {
        assertThat(validate(TWO_INTEGERS, "{\"formula\": \"b > h\", \"tolerance\": 0}"))
                .containsExactly(violation("criterion.formula", "item.criterion.calculated.formula_invalid"));
    }

    @Test
    @DisplayName("HU38: a/b con b desde 0 se rechaza al dar de alta, no en el intento")
    void aDivisionByZeroInsideTheRangeIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "a", "min": 1, "max": 5, "type": "INTEGER"},
                               {"name": "b", "min": 0, "max": 5, "type": "INTEGER"}]}
                """, """
                {"formula": "a / b", "tolerance": 0}
                """)).containsExactly(
                violation("criterion.formula", "item.criterion.calculated.formula_not_finite_in_range"));
    }

    @Test
    @DisplayName("HU38: sqrt(x) con x negativo se rechaza al dar de alta")
    void aSquareRootOfANegativeInsideTheRangeIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": -5, "max": 5, "type": "INTEGER"}]}
                """, """
                {"formula": "sqrt(x)", "tolerance": 0}
                """)).containsExactly(
                violation("criterion.formula", "item.criterion.calculated.formula_not_finite_in_range"));
    }

    @Test
    @DisplayName("HU38: el margen de error es obligatorio y no negativo, como en numerica (HU37)")
    void theToleranceIsRequiredAndNotNegative() {
        assertThat(validate(TWO_INTEGERS, "{\"formula\": \"b * h\"}"))
                .containsExactly(violation("criterion.tolerance", "item.criterion.calculated.tolerance_required"));
        assertThat(validate(TWO_INTEGERS, "{\"formula\": \"b * h\", \"tolerance\": -1}"))
                .containsExactly(violation("criterion.tolerance", "item.criterion.calculated.tolerance_negative"));
    }

    @Test
    @DisplayName("HU38 / HU15: una formula en el payload se rechaza, porque el payload lo ve el alumno")
    void aFormulaInThePayloadIsRejected() {
        assertThat(validate("""
                {"formula": "b * h", "variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                                                   {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
                """, "{\"formula\": \"b * h\", \"tolerance\": 0}"))
                .containsExactly(violation("payload.formula", "item.payload.calculated.formula_must_be_in_criterion"));
    }

    @Test
    @DisplayName("HU38 review: tolerancia 0 con formulas periodicas o con decimales se rechaza al dar de alta")
    void toleranceZeroWithDecimalsOrPeriodicResultIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "a", "min": 1, "max": 5, "type": "INTEGER"},
                               {"name": "b", "min": 1, "max": 5, "type": "INTEGER"}]}
                """, """
                {"formula": "a / b", "tolerance": 0}
                """)).containsExactly(
                violation("criterion.tolerance", "item.criterion.calculated.tolerance_positive_required"));

        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1.0, "max": 5.0, "type": "DECIMAL"}]}
                """, """
                {"formula": "x * 2", "tolerance": 0}
                """)).containsExactly(
                violation("criterion.tolerance", "item.criterion.calculated.tolerance_positive_required"));
    }

    @Test
    @DisplayName("HU38 review: con margen positivo (tolerance > 0), las formulas con decimales se aceptan")
    void tolerancePositiveWithDecimalsIsAccepted() {
        assertThat(validate("""
                {"variables": [{"name": "a", "min": 1, "max": 5, "type": "INTEGER"},
                               {"name": "b", "min": 1, "max": 5, "type": "INTEGER"}]}
                """, """
                {"formula": "a / b", "tolerance": 0.01}
                """)).isEmpty();
    }

    @Test
    @DisplayName("HU38 review: tolerancia 0 solo se admite si la formula produce unicamente enteros en el rango")
    void toleranceZeroWithIntegerOnlyFormulaIsAccepted() {
        assertThat(validate(TWO_INTEGERS, """
                {"formula": "b * h", "tolerance": 0}
                """)).isEmpty();
    }

    @Test
    @DisplayName("HU38: payload o criterion que no son objetos se rechazan sin romper")
    void nonObjectsAreRejected() {
        assertThat(validate("[]", "\"x\"")).containsExactly(
                violation("payload", "item.payload.calculated.must_be_object"),
                violation("criterion", "item.criterion.calculated.must_be_object"));
    }
}

