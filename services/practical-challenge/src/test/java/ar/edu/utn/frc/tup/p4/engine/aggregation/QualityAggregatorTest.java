package ar.edu.utn.frc.tup.p4.engine.aggregation;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QualityAggregatorTest {

    private final QualityAggregator aggregator = new QualityAggregator();

    @Test
    void renormalizationIsANoOpWhenEveryDimensionAppliesAndWeightsSumToOneHundred() {
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 90),
                completed(DimensionType.PERFORMANCE, EvaluationSource.SANDBOX, 80),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 70),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 60));

        AggregationOutcome outcome = aggregator.aggregate(scores, EvaluationProfiles.advanced());

        assertEquals(0, outcome.getQuality().compareTo(BigDecimal.valueOf(78)));
        assertTrue(outcome.getDimensionResults().stream()
                .allMatch(result -> result.getWeight().compareTo(BigDecimal.ZERO) > 0));
    }

    @Test
    void cappedCorrectnessBelowThresholdDoesNotCreditTheOtherDimensions() {
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 30),
                completed(DimensionType.PERFORMANCE, EvaluationSource.SANDBOX, 100),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 100),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 100));

        AggregationOutcome outcome = aggregator.aggregate(scores, EvaluationProfiles.advanced());

        assertTrue(outcome.isCorrectnessCapped());
        assertEquals(0, outcome.getQuality().compareTo(BigDecimal.valueOf(12)));
    }

    @Test
    void renormalizesWeightsWhenComplexityAndStyleDoNotApply() {
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 100),
                completed(DimensionType.PERFORMANCE, EvaluationSource.SANDBOX, 100),
                notApplicable(DimensionType.COMPLEXITY),
                notApplicable(DimensionType.STYLE));

        AggregationOutcome outcome = aggregator.aggregate(scores, EvaluationProfiles.advanced());

        assertEquals(0, outcome.getQuality().compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    void qualityIsNullWhileADynamicDimensionIsPendingTheSandbox() {
        List<DimensionScore> scores = List.of(
                pending(DimensionType.CORRECTNESS),
                pending(DimensionType.PERFORMANCE),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 100),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 100));

        AggregationOutcome outcome = aggregator.aggregate(scores, EvaluationProfiles.advanced());

        assertNull(outcome.getQuality());
    }


    @Test
    void aPerfectSolutionScoresOneHundredWhenARenormalizedWeightDoesNotDivideEvenly() {
        EvaluationProfile even = EvaluationProfile.builder()
                .id("even").language(ProgrammingLanguage.JAVA).correctnessThreshold(BigDecimal.valueOf(60))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(25))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(25))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(25))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(25))
                .build();
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 100),
                notApplicable(DimensionType.PERFORMANCE),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 100),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 100));

        AggregationOutcome outcome = aggregator.aggregate(scores, even);

        assertEquals(0, outcome.getQuality().compareTo(BigDecimal.valueOf(100)));
        assertEquals(0, sum(outcome, DimensionResult::getContribution).compareTo(outcome.getQuality()));
    }

    @Test
    void aPerfectScoreDoesNotOverflowWhenRoundedWeightsTotal100Point01() {
        EvaluationProfile profile = EvaluationProfile.builder()
                .id("rounded-overflow").language(ProgrammingLanguage.JAVA).correctnessThreshold(BigDecimal.ZERO)
                .weight(DimensionType.CORRECTNESS, BigDecimal.TEN)
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(40))
                .weight(DimensionType.COMPLEXITY, BigDecimal.TEN)
                .weight(DimensionType.STYLE, BigDecimal.valueOf(40))
                .build();
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 100),
                notApplicable(DimensionType.PERFORMANCE),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 100),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 100));

        AggregationOutcome outcome = aggregator.aggregate(scores, profile);

        assertEquals(0, sum(outcome, DimensionResult::getWeight).compareTo(new BigDecimal("100.01")));
        assertEquals(0, outcome.getQuality().compareTo(new BigDecimal("100.00")));
        assertEquals(0, sum(outcome, DimensionResult::getContribution).compareTo(outcome.getQuality()));
    }

    @Test
    void theContributionsAddUpToTheQualityWhenTheWeightsAreRenormalized() {
        EvaluationProfile even = EvaluationProfile.builder()
                .id("even").language(ProgrammingLanguage.JAVA).correctnessThreshold(BigDecimal.ZERO)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(30))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(30))
                .weight(DimensionType.STYLE, BigDecimal.ZERO)
                .build();
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 77),
                completed(DimensionType.PERFORMANCE, EvaluationSource.SANDBOX, 61),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 88),
                notApplicable(DimensionType.STYLE));

        AggregationOutcome outcome = aggregator.aggregate(scores, even);

        assertEquals(0, sum(outcome, DimensionResult::getContribution).compareTo(outcome.getQuality()));
    }

    @Test
    void theContributionsAddUpToTheQualityWhenCorrectnessCapsTheRest() {
        List<DimensionScore> scores = List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 33),
                completed(DimensionType.PERFORMANCE, EvaluationSource.SANDBOX, 100),
                completed(DimensionType.COMPLEXITY, EvaluationSource.STATIC, 100),
                completed(DimensionType.STYLE, EvaluationSource.STATIC, 100));

        AggregationOutcome outcome = aggregator.aggregate(scores, EvaluationProfiles.advanced());

        assertTrue(outcome.isCorrectnessCapped());
        assertEquals(0, sum(outcome, DimensionResult::getContribution).compareTo(outcome.getQuality()));
        assertEquals(0, outcome.getQuality().compareTo(new BigDecimal("13.20")));
    }

    @Test
    void apportionSharesTheRoundingSoThatTheAmountsReachTheTotal() {
        List<BigDecimal> shares = Apportionment.apportion(List.of(new BigDecimal("33.3333"),
                new BigDecimal("33.3333"), new BigDecimal("33.3334")), new BigDecimal("100.00"));

        assertEquals(0, shares.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .compareTo(new BigDecimal("100.00")));
        assertEquals(0, shares.get(2).compareTo(new BigDecimal("33.34")));
    }

    private BigDecimal sum(AggregationOutcome outcome, Function<DimensionResult, BigDecimal> field) {
        return outcome.getDimensionResults().stream().map(field).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private DimensionScore completed(DimensionType type, EvaluationSource source, int subScore) {
        return DimensionScore.builder()
                .dimensionType(type)
                .source(source)
                .state(DimensionState.COMPLETED)
                .subScore(BigDecimal.valueOf(subScore))
                .build();
    }

    private DimensionScore notApplicable(DimensionType type) {
        return DimensionScore.builder()
                .dimensionType(type)
                .source(EvaluationSource.STATIC)
                .state(DimensionState.NOT_APPLICABLE)
                .build();
    }

    private DimensionScore pending(DimensionType type) {
        return DimensionScore.builder()
                .dimensionType(type)
                .source(EvaluationSource.SANDBOX)
                .state(DimensionState.PENDING_SANDBOX)
                .build();
    }

    @Test
    void aPendingCriteriaBlockWithWeightZeroDoesNotHoldTheGradeBack() {
        EvaluationProfile profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVA)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(100))
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.ZERO)
                .correctnessThreshold(BigDecimal.valueOf(60)).build();

        AggregationOutcome outcome = aggregator.aggregate(List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 100),
                criteria(DimensionState.PENDING_REVIEW)), profile);

        assertEquals(0, outcome.getQuality().compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    void aPendingCriteriaBlockWithPositiveWeightStillHoldsTheGradeBack() {
        EvaluationProfile profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVA)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(60))
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.valueOf(40))
                .correctnessThreshold(BigDecimal.valueOf(60)).build();

        AggregationOutcome outcome = aggregator.aggregate(List.of(
                completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 100),
                criteria(DimensionState.PENDING_REVIEW)), profile);

        assertNull(outcome.getQuality());
    }

    private DimensionScore criteria(DimensionState state) {
        return DimensionScore.builder().dimensionType(DimensionType.CUSTOM_CRITERIA)
                .source(EvaluationSource.STATIC).state(state).build();
    }
}
