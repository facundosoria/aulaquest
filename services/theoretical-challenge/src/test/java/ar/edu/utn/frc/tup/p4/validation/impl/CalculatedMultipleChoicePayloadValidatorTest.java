package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.services.impl.CalculatedDistractorGeneratorImpl;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HU38: alta de una calculada de opcion multiple y su escenario 4 (distractores repetidos). */
class CalculatedMultipleChoicePayloadValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String BASE_AND_HEIGHT = """
            {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                           {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
            """;

    private final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();

    private final CalculatedMultipleChoicePayloadValidator validator = new CalculatedMultipleChoicePayloadValidator(
            new CalculatedDefinitionRules(evaluator), new CalculatedDistractorGeneratorImpl(evaluator));

    private List<PayloadViolation> validate(final String payload, final String criterion) {
        return validator.validate(MAPPER.readTree(payload), MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("supportedType es CALCULATED_MULTIPLE_CHOICE")
    void supportedTypeIsCalculatedMultipleChoice() {
        assertThat(validator.supportedType()).isEqualTo(ItemType.CALCULATED_MULTIPLE_CHOICE);
    }

    @Test
    @DisplayName("HU38-CA1: b*h con la cantidad de distractores por defecto se acepta, sin margen de error")
    void aValidMultipleChoiceIsAccepted() {
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h\"}")).isEmpty();
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h\", \"distractor_count\": 5}")).isEmpty();
    }

    @Test
    @DisplayName("HU38 escenario 4: una formula que da siempre lo mismo no genera distractores distintos y se rechaza")
    void aConstantFormulaIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]}
                """, "{\"formula\": \"0 * x + 5\"}"))
                .containsExactly(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated_multiple_choice.distractors_not_distinct"));
    }

    @Test
    @DisplayName("HU38 escenario 4: un rango con menos resultados posibles que opciones se rechaza")
    void aRangeWithTooFewResultsIsRejected() {
        assertThat(validate("""
                {"variables": [{"name": "x", "min": 1, "max": 2, "type": "INTEGER"}]}
                """, "{\"formula\": \"x\", \"distractor_count\": 2}"))
                .containsExactly(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated_multiple_choice.distractors_not_distinct"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "6", "2.5", "\"tres\""})
    @DisplayName("HU38: la cantidad de distractores va de 2 a 5")
    void theDistractorCountIsBounded(final String count) {
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h\", \"distractor_count\": " + count + "}"))
                .containsExactly(new PayloadViolation("criterion.distractor_count",
                        "item.criterion.calculated_multiple_choice.distractor_count_invalid"));
    }

    @Test
    @DisplayName("HU38-CA2: tambien la opcion multiple rechaza una variable no declarada")
    void anUndeclaredVariableIsRejected() {
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h * z\"}"))
                .contains(new PayloadViolation("criterion.formula",
                        "item.criterion.calculated.undeclared_variable_in_formula"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "\"texto\"", "5"})
    @DisplayName("HU107-CA1 · HU38: un criterion que no es objeto se rechaza sin evaluar la cantidad de distractores")
    void aCriterionThatIsNotAnObjectIsRejected(final String criterion) {
        assertThat(validate(BASE_AND_HEIGHT, criterion))
                .containsExactly(new PayloadViolation("criterion", "item.criterion.calculated.must_be_object"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: distractor_count en null se toma como ausente (usa el valor por defecto)")
    void aNullDistractorCountMeansDefault() {
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h\", \"distractor_count\": null}")).isEmpty();
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: distractor_count fuera del rango de un int se rechaza como invalido")
    void aDistractorCountBeyondIntRangeIsRejected() {
        assertThat(validate(BASE_AND_HEIGHT, "{\"formula\": \"b * h\", \"distractor_count\": 3000000000}"))
                .containsExactly(new PayloadViolation("criterion.distractor_count",
                        "item.criterion.calculated_multiple_choice.distractor_count_invalid"));
    }
}

