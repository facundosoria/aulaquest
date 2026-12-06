package ar.edu.utn.frc.tup.p4.engine.aggregation;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaScorer;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Protects the legacy two-level calculation from accidental global flattening. */
class LegacyRubricCompositionTest {
    private final CriteriaScorer scorer = new CriteriaScorer();
    private final QualityAggregator aggregator = new QualityAggregator();

    @Test
    void nonApplicableCriterionRenormalizesInsideItsBlockAndKeepsTheLegacyEightyEight() {
        var block = scorer.score(PendingPolicy.HOLD, List.of(criterion("a", CriterionStatus.COMPLETED, "100"),
                criterion("b", CriterionStatus.NOT_APPLICABLE, null)));

        assertThat(block.countedWeight()).isEqualByComparingTo("50");
        assertThat(block.score()).isEqualByComparingTo("100");
        assertThat(aggregate(block, 80).getQuality()).isEqualByComparingTo("88");
        // Global flattening would produce 85 (renormalized) or 68 (not renormalized), both incorrect for legacy.
    }

    @Test
    void holdKeepsLegacyGradePendingWhileExcludeRetainsItsOriginalBlockContribution() {
        var criteria = List.of(criterion("a", CriterionStatus.COMPLETED, "100"),
                criterion("b", CriterionStatus.PENDING, null));
        var held = scorer.score(PendingPolicy.HOLD, criteria);
        var excluded = scorer.score(PendingPolicy.EXCLUDE, criteria);

        assertThat(aggregate(held, 80).getQuality()).isNull();
        assertThat(aggregate(excluded, 80).getQuality()).isEqualByComparingTo("88");
    }

    @Test
    void legacyCorrectnessCapStillSuppressesTheCompletedBlockUnlikeTheNewNoSkippingPolicy() {
        var block = scorer.score(PendingPolicy.HOLD, List.of(criterion("a", CriterionStatus.COMPLETED, "100"),
                criterion("b", CriterionStatus.COMPLETED, "100")));
        var outcome = aggregate(block, 40);

        assertThat(outcome.isCorrectnessCapped()).isTrue();
        assertThat(outcome.getQuality()).isEqualByComparingTo("24");
    }

    private AggregationOutcome aggregate(CriteriaReport report, int correctness) {
        var profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVA)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(60))
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.valueOf(40))
                .correctnessThreshold(BigDecimal.valueOf(60)).build();
        var tests = DimensionScore.builder().dimensionType(DimensionType.CORRECTNESS).source(EvaluationSource.SANDBOX)
                .state(DimensionState.COMPLETED).subScore(BigDecimal.valueOf(correctness)).build();
        var criteria = DimensionScore.builder().dimensionType(DimensionType.CUSTOM_CRITERIA).source(EvaluationSource.STATIC)
                .state(report.score() == null ? DimensionState.PENDING_REVIEW : DimensionState.COMPLETED)
                .subScore(report.score()).build();
        return aggregator.aggregate(List.of(tests, criteria), profile);
    }

    private static CriterionResult criterion(String id, CriterionStatus status, String score) {
        return new CriterionResult(id, id, status, score == null ? null : new BigDecimal(score),
                BigDecimal.valueOf(50), Applicability.APPLICABLE, List.of(), 0, List.of(), Map.of(), "tool", "1", null);
    }
}
