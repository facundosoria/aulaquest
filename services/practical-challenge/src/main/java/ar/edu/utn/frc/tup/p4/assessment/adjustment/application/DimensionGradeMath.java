package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.engine.aggregation.AggregationOutcome;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure calculation for dimension-based grade adjustments, delegating weight renormalization,
 * correctness threshold capping, and largest-remainder contribution apportionment to
 * {@link QualityAggregator}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DimensionGradeMath {

    private DimensionGradeMath() {
    }

    /**
     * Recalculates dimension weights, contributions, capping flags, and overall quality
     * against the frozen {@link EvaluationProfile}.
     *
     * @param criteria complete list of dimension snapshots with current scores and {@code edited} flags
     * @param profile frozen evaluation profile used by the original correction
     * @return calculated quality, {@code null} {@code requiredMinimumsMet}, and updated immutable dimension list
     */
    public static CriterionGradeMath.Result calculate(
            List<GradeAdjustmentCriterion> criteria,
            EvaluationProfile profile) {
        Objects.requireNonNull(criteria, "criteria is required");
        Objects.requireNonNull(profile, "profile is required");

        List<DimensionType> types = new ArrayList<>(criteria.size());
        List<DimensionScore> scores = new ArrayList<>(criteria.size());
        for (GradeAdjustmentCriterion row : criteria) {
            Objects.requireNonNull(row, "dimension row is required");
            DimensionType type = DimensionType.valueOf(row.criterionId());
            types.add(type);
            scores.add(toDimensionScore(row, type));
        }

        AggregationOutcome outcome = new QualityAggregator().aggregate(scores, profile);
        List<DimensionResult> results = outcome.getDimensionResults();
        boolean correctnessCapped = outcome.isCorrectnessCapped();

        List<GradeAdjustmentCriterion> updated = new ArrayList<>(criteria.size());
        for (int i = 0; i < criteria.size(); i++) {
            GradeAdjustmentCriterion row = criteria.get(i);
            DimensionType type = types.get(i);
            DimensionResult result = results.get(i);
            boolean capped = !row.notApplicable()
                    && correctnessCapped
                    && type != DimensionType.CORRECTNESS;
            BigDecimal score = row.notApplicable()
                    ? (row.score() == null ? BigDecimal.ZERO : row.score())
                    : row.score();
            BigDecimal contribution = result.getContribution() == null ? BigDecimal.ZERO : result.getContribution();

            updated.add(new GradeAdjustmentCriterion(
                    GradeAdjustmentKind.DIMENSION,
                    row.criterionId(),
                    row.label(),
                    profile.weightOf(type),
                    result.getWeight(),
                    score,
                    contribution,
                    null,
                    null,
                    row.notApplicable(),
                    row.edited(),
                    row.source(),
                    capped));
        }

        return new CriterionGradeMath.Result(outcome.getQuality(), null, List.copyOf(updated));
    }

    private static DimensionScore toDimensionScore(GradeAdjustmentCriterion row, DimensionType type) {
        EvaluationSource source = resolveSource(row.source(), type);
        if (row.notApplicable()) {
            return DimensionScore.builder()
                    .dimensionType(type)
                    .source(source)
                    .state(DimensionState.NOT_APPLICABLE)
                    .subScore(null)
                    .build();
        }
        if (row.score() == null) {
            throw new IllegalArgumentException("Applicable dimension " + type + " requires a score");
        }
        return DimensionScore.builder()
                .dimensionType(type)
                .source(source)
                .state(DimensionState.COMPLETED)
                .subScore(row.score())
                .build();
    }

    private static EvaluationSource resolveSource(String source, DimensionType type) {
        if (source == null || source.isBlank()) {
            return null;
        }
        if (EvaluationSource.SANDBOX.name().equals(source)) {
            return EvaluationSource.SANDBOX;
        }
        if (EvaluationSource.STATIC.name().equals(source)) {
            return EvaluationSource.STATIC;
        }
        return type == DimensionType.CORRECTNESS || type == DimensionType.PERFORMANCE
                ? EvaluationSource.SANDBOX
                : EvaluationSource.STATIC;
    }
}
