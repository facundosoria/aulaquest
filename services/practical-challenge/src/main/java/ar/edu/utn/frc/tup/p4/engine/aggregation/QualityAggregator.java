package ar.edu.utn.frc.tup.p4.engine.aggregation;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;

import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * Turns the raw {@link DimensionScore} of every dimension into the
 * weighted {@link DimensionResult} list and the overall quality, per
 * the profile: weights are renormalized over the dimensions that apply
 * to this solution's language, and correctness caps the rest when it
 * falls below the profile's threshold. All arithmetic uses
 * {@link BigDecimal}. Amounts are shown with two decimal places, but they are
 * computed from the exact ratios and only then rounded, apportioning the
 * rounding with the largest-remainder method: the contributions add up to exactly
 * the quality, so a perfect solution always scores 100.00 however the weights
 * divide. The weights shown stay the plain two-decimal rounding they always had.
 */
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class QualityAggregator {

    /**
     * Denominator used to turn a percentage weight into a fraction.
     */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * Decimal places kept in every computed amount.
     */
    private static final int SCALE = 2;

    /**
     * Precision of the exact ratios computed before rounding.
     */
    private static final MathContext EXACT = new MathContext(30, RoundingMode.HALF_UP);

    /**
     * Aggregates the raw scores of every dimension into a weighted
     * result and, when possible, an overall quality.
     * @param scores the raw score of each dimension
     * @param profile the rubric to weigh them against
     * @return the aggregation outcome
     */
    public AggregationOutcome aggregate(List<DimensionScore> scores, EvaluationProfile profile) {
        BigDecimal applicableWeightSum = applicableWeightSum(scores, profile);
        List<BigDecimal> exactWeights = scores.stream()
                .map(score -> exactWeightOf(score, profile, applicableWeightSum)).toList();
        List<BigDecimal> weights = exactWeights.stream()
                .map(weight -> weight.setScale(SCALE, RoundingMode.HALF_UP)).toList();

        if (isAnyPending(scores, profile)) {
            return AggregationOutcome.builder()
                    .dimensionResults(pendingResults(scores, exactWeights, weights))
                    .quality(null)
                    .correctnessCapped(false)
                    .build();
        }

        boolean capped = isCorrectnessCapped(scores, profile);
        List<BigDecimal> exactContributions = IntStream.range(0, scores.size())
                .mapToObj(index -> exactContributionOf(scores.get(index), exactWeights.get(index), capped))
                .toList();
        BigDecimal quality = exactContributions.stream().filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(SCALE, RoundingMode.HALF_UP);
        List<BigDecimal> contributions = apportionPresent(exactContributions, quality);

        List<DimensionResult> results = IntStream.range(0, scores.size())
                .mapToObj(index -> result(scores.get(index), weights.get(index), contributions.get(index)))
                .toList();
        return AggregationOutcome.builder()
                .dimensionResults(results)
                .quality(quality)
                .correctnessCapped(capped)
                .build();
    }

    private BigDecimal applicableWeightSum(List<DimensionScore> scores, EvaluationProfile profile) {
        return scores.stream()
                .filter(score -> score.getState() != DimensionState.NOT_APPLICABLE)
                .map(score -> profile.weightOf(score.getDimensionType()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal exactWeightOf(DimensionScore score, EvaluationProfile profile, BigDecimal applicableWeightSum) {
        if (score.getState() == DimensionState.NOT_APPLICABLE || applicableWeightSum.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return profile.weightOf(score.getDimensionType()).multiply(HUNDRED).divide(applicableWeightSum, EXACT);
    }

    // Contribution before rounding; a capped quality credits only correctness.
    private BigDecimal exactContributionOf(DimensionScore score, BigDecimal exactWeight, boolean capped) {
        if (capped && score.getDimensionType() != DimensionType.CORRECTNESS) {
            return BigDecimal.ZERO;
        }
        if (score.getState() != DimensionState.COMPLETED) {
            return null;
        }
        return score.getSubScore().multiply(exactWeight).divide(HUNDRED, EXACT);
    }

    // A criteria block with weight zero does not count, so it cannot hold the grade back
    private boolean isAnyPending(List<DimensionScore> scores, EvaluationProfile profile) {
        return scores.stream().filter(score -> !isInertCriteria(score, profile))
                .anyMatch(score -> score.getState() == DimensionState.PENDING_SANDBOX
                        || score.getState() == DimensionState.PENDING_REVIEW);
    }

    private boolean isInertCriteria(DimensionScore score, EvaluationProfile profile) {
        return score.getDimensionType() == DimensionType.CUSTOM_CRITERIA
                && profile.weightOf(DimensionType.CUSTOM_CRITERIA).signum() == 0;
    }

    // No quality yet while a dimension is pending: round each contribution.
    private List<DimensionResult> pendingResults(List<DimensionScore> scores, List<BigDecimal> exactWeights,
            List<BigDecimal> weights) {
        return IntStream.range(0, scores.size()).mapToObj(index -> {
            BigDecimal exact = exactContributionOf(scores.get(index), exactWeights.get(index), false);
            return result(scores.get(index), weights.get(index),
                    exact == null ? null : exact.setScale(SCALE, RoundingMode.HALF_UP));
        }).toList();
    }

    private DimensionResult result(DimensionScore score, BigDecimal weight, BigDecimal contribution) {
        return DimensionResult.builder()
                .dimensionType(score.getDimensionType())
                .source(score.getSource())
                .state(score.getState())
                .subScore(score.getSubScore())
                .weight(weight)
                .contribution(contribution)
                .build();
    }

    private boolean isCorrectnessCapped(List<DimensionScore> scores, EvaluationProfile profile) {
        return scores.stream()
                .filter(score -> score.getDimensionType() == DimensionType.CORRECTNESS)
                .findFirst()
                .filter(score -> score.getState() == DimensionState.COMPLETED)
                .map(score -> score.getSubScore().compareTo(thresholdOf(profile)) < 0)
                .orElse(false);
    }

    private BigDecimal thresholdOf(EvaluationProfile profile) {
        return profile.getCorrectnessThreshold() == null ? BigDecimal.ZERO : profile.getCorrectnessThreshold();
    }

    // Apportions the amounts that exist and leaves the missing ones as null.
    private List<BigDecimal> apportionPresent(List<BigDecimal> exact, BigDecimal total) {
        List<BigDecimal> shares = Apportionment.apportion(exact.stream().filter(Objects::nonNull).toList(), total);
        List<BigDecimal> result = new ArrayList<>(exact.size());
        int next = 0;
        for (BigDecimal value : exact) {
            result.add(value == null ? null : shares.get(next++));
        }
        return result;
    }
}
