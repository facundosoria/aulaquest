package ar.edu.utn.frc.tup.p4.refactoring.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefactoringPolicyParserTest {

    private static final String VALID = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 10
              style:
                max_regression_pct: 0
            """;

    @Test
    void readsAValidManifest() {
        RefactoringPolicy policy = RefactoringPolicyParser.parse(VALID);

        assertThat(policy.minComplexityImprovementPct()).isEqualByComparingTo(BigDecimal.TEN);
        assertThat(policy.maxStyleRegressionPct()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void acceptsAnIntegralSchemaVersionWrittenAsADecimal() {
        RefactoringPolicy policy = RefactoringPolicyParser.parse(VALID.replace("schema_version: 1",
                "schema_version: 1.0"));

        assertThat(policy.minComplexityImprovementPct()).isEqualByComparingTo("10");
    }

    @Test
    void rejectsNonFiniteThresholdsAsInvalidPolicy() {
        for (String value : List.of(".nan", ".inf", "-.inf", "1e309")) {
            assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("min_improvement_pct: 10",
                    "min_improvement_pct: " + value)))
                    .as(value)
                    .isInstanceOf(InvalidRefactoringPolicyException.class)
                    .hasMessageContaining("min_improvement_pct")
                    .hasMessageContaining("finite");
        }
    }

    @Test
    void rejectsAHugeIntegerThresholdAsOutOfRange() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("min_improvement_pct: 10",
                "min_improvement_pct: " + "9".repeat(400))))
                .isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("between 0 and 100");
    }

    @Test
    void requiresTheMaintainabilityGate() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace(
                "require_improvement: true", "require_improvement: false")))
                .isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("require_improvement");
    }

    @Test
    void rejectsAnUnsupportedSchemaVersion() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("schema_version: 1",
                "schema_version: 2"))).isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("schema_version");
    }

    @Test
    void rejectsAnotherChallengeType() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("type: REFACTORING",
                "type: BUG_FIXING"))).isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("type must be REFACTORING");
    }

    @Test
    void requiresTheBehaviorPreservationGate() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace(
                "require_all_regression_tests_pass: true", "require_all_regression_tests_pass: false")))
                .isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("require_all_regression_tests_pass");
    }

    @Test
    void rejectsANonNumericThreshold() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("min_improvement_pct: 10",
                "min_improvement_pct: high"))).isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("min_improvement_pct");
    }

    @Test
    void rejectsANegativeThreshold() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("max_regression_pct: 0",
                "max_regression_pct: -1"))).isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("max_regression_pct");
    }

    @Test
    void rejectsAThresholdOutsideThePercentageRange() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse(VALID.replace("min_improvement_pct: 10",
                "min_improvement_pct: 101"))).isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("between 0 and 100");
    }

    @Test
    void rejectsAnEmptyManifest() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse("  "))
                .isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void rejectsMalformedYaml() {
        assertThatThrownBy(() -> RefactoringPolicyParser.parse("schema_version: ["))
                .isInstanceOf(InvalidRefactoringPolicyException.class)
                .hasMessageContaining("not valid YAML");
    }
}
