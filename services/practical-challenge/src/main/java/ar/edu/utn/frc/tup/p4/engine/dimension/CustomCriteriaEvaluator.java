package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;

import lombok.NoArgsConstructor;

/**
 * Reads the score of the configurable criteria block off the {@link CriteriaReport}. It exists only for
 * the rubrics that configure criteria, so a rubric without them is evaluated exactly as before. A block
 * that must wait for a pending criterion is {@link DimensionState#PENDING_REVIEW}: it is never scored zero.
 */
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class CustomCriteriaEvaluator implements Evaluator {

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionType dimensionType() {
        return DimensionType.CUSTOM_CRITERIA;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public EvaluationSource source() {
        return EvaluationSource.STATIC;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean appliesTo(EvaluationProfile profile) {
        return profile.hasCriteria();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionScore evaluate(EvaluationContext context) {
        CriteriaReport report = context.getCriteriaReport();
        DimensionScore.DimensionScoreBuilder score = DimensionScore.builder()
                .dimensionType(DimensionType.CUSTOM_CRITERIA).source(EvaluationSource.STATIC);
        if (report == null || report.state() == CriteriaReport.State.NOT_APPLICABLE) {
            return score.state(DimensionState.NOT_APPLICABLE).build();
        }
        if (report.state() == CriteriaReport.State.PENDING_REVIEW) {
            return score.state(DimensionState.PENDING_REVIEW).build();
        }
        return score.state(DimensionState.COMPLETED).subScore(report.score()).build();
    }
}
