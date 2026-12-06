package ar.edu.utn.frc.tup.p4.engine.rubric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingScoreCalculatorTest {

    private final GradingScoreCalculator calculator = new GradingScoreCalculator();

    @Test
    void calculatesWithPinnedWeightsAndReordersScoresByRubricNotModelOrder() {
        var version = version(DefaultGradingRubric.create());
        var scores = List.of(score("code_quality", "90"), score("functional_correctness", "40"));

        var result = calculator.calculate(version, scores, "Partial implementation.");

        assertThat(result.rubricVersionId()).isEqualTo(version.versionId());
        assertThat(result.grade()).isEqualByComparingTo("55.00");
        assertThat(result.criteria()).extracting(GradingScoreCalculator.WeightedCriterion::criterionId)
                .containsExactly("functional_correctness", "code_quality");
        assertThat(result.criteria()).extracting(GradingScoreCalculator.WeightedCriterion::weight)
                .containsExactly(new BigDecimal("70"), new BigDecimal("30"));
        assertThat(result.summary()).isEqualTo("Partial implementation.");
        assertThat(result.criteria().getFirst().feedback()).isEqualTo("Observed evidence.");
    }

    @Test
    void roundsOnlyTheFinalGradeRatherThanEveryContribution() {
        var rubric = new GradingRubric(List.of(criterion("first", "33.33"),
                criterion("second", "33.33"), criterion("third", "33.34")), List.of());

        var result = calculator.calculate(version(rubric), List.of(score("first", "1"),
                score("second", "1"), score("third", "1")), "Limited progress.");

        assertThat(result.grade()).isEqualTo(new BigDecimal("1.00"));
        assertThat(result.criteria().getFirst().contribution()).isEqualByComparingTo("0.3333");
        BigDecimal sum = result.criteria().stream().map(GradingScoreCalculator.WeightedCriterion::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("1");
    }

    @Test
    void roundsHalfUpAtTwoDecimalPlaces() {
        var rubric = new GradingRubric(List.of(criterion("first", "50.5"), criterion("second", "49.5")), List.of());

        var result = calculator.calculate(version(rubric), List.of(score("first", "1"), score("second", "0")), "Some progress.");

        assertThat(result.grade()).isEqualTo(new BigDecimal("0.51"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "100", "80.000"})
    void acceptsIntegerScoresIncludingBoundariesAndEquivalentDecimalScales(String value) {
        var rubric = new GradingRubric(List.of(criterion("design", "100")), List.of());

        var result = calculator.calculate(version(rubric), List.of(score("design", value)), "Evidence summary.");

        assertThat(result.grade()).isEqualByComparingTo(value);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"-1", "100.01", "101", "0.1", "99.999"})
    void rejectsAbsentOutOfRangeOrFractionalScores(String value) {
        var scores = List.of(new GradingScoreCalculator.CriterionScore("design",
                value == null || value.isEmpty() ? null : new BigDecimal(value), "Evidence."));

        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(singleCriterionVersion(), scores, "Summary."));
    }

    @Test
    void rejectsMissingDuplicateUnknownOrNullCriteriaRatherThanRedistributingWeights() {
        var version = version(DefaultGradingRubric.create());
        var correctness = score("functional_correctness", "50");

        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(version, List.of(), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(version, List.of(correctness), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(version, List.of(correctness, correctness), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(version, List.of(correctness, score("unknown", "90")), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(version, Arrays.asList(correctness, null), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(version, List.of(correctness, score(null, "90")), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(singleCriterionVersion(), List.of(score("design", "1"), score("extra", "1")), "Summary."));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void rejectsBlankSummaryOrCriterionFeedback(String text) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(singleCriterionVersion(), List.of(score("design", "50")), text));
        var score = new GradingScoreCalculator.CriterionScore("design", BigDecimal.ONE, text);
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculator.calculate(singleCriterionVersion(), List.of(score), "Summary."));
    }

    @Test
    void requiresTheExactConfigurationAndScoreCollection() {
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(null, List.of(), "Summary."));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(singleCriterionVersion(), null, "Summary."));
    }

    @Test
    void doesNotRetainTheMutableInputOrExposeMutableResults() {
        var scores = new ArrayList<>(List.of(score("design", "50")));
        var result = calculator.calculate(singleCriterionVersion(), scores, "Summary.");
        scores.clear();

        assertThat(result.criteria()).hasSize(1);
        assertThatThrownBy(() -> result.criteria().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void keepsEarlierVersionWeightsEvenAfterTeacherCreatesDifferentContent() {
        var first = version(new GradingRubric(List.of(criterion("first", "70"), criterion("second", "30")), List.of()));
        var second = new GradingRubricVersion(UUID.randomUUID(), first.challengeId(), 2, first.promptTemplateVersion(),
                new GradingRubric(List.of(criterion("first", "20"), criterion("second", "80")), List.of()));
        var scores = List.of(score("first", "100"), score("second", "0"));

        assertThat(calculator.calculate(first, scores, "Summary.").grade()).isEqualByComparingTo("70");
        assertThat(calculator.calculate(second, scores, "Summary.").grade()).isEqualByComparingTo("20");
    }

    @Test
    void doesNotIncludeUntrustedContentInValidationErrors() {
        var score = new GradingScoreCalculator.CriterionScore("secret-provider-content", BigDecimal.ONE, "Secret feedback.");

        assertThatThrownBy(() -> calculator.calculate(singleCriterionVersion(), List.of(score), "Summary."))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("secret-provider-content");
    }

    private static GradingScoreCalculator.CriterionScore score(String id, String value) {
        return new GradingScoreCalculator.CriterionScore(id, new BigDecimal(value), "Observed evidence.");
    }

    private static GradingRubric.Criterion criterion(String id, String weight) {
        return new GradingRubric.Criterion(id, "Criterion", "Description", new BigDecimal(weight));
    }

    private static GradingRubricVersion singleCriterionVersion() {
        return version(new GradingRubric(List.of(criterion("design", "100")), List.of()));
    }

    private static GradingRubricVersion version(GradingRubric rubric) {
        return new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, rubric);
    }
}
