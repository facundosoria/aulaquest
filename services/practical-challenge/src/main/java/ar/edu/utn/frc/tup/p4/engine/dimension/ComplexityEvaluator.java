package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import lombok.NoArgsConstructor;

/**
 * Reads the complexity score off the {@link StaticAnalysisReport}. It
 * never runs anything itself: the report was already produced by the
 * language's {@link ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzer}.
 */
@NoArgsConstructor
public final class ComplexityEvaluator implements Evaluator {

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionType dimensionType() {
        return DimensionType.COMPLEXITY;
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
    public DimensionScore evaluate(EvaluationContext context) {
        StaticAnalysisReport report = context.getStaticAnalysisReport();
        if (report == null || report.getUnavailableReason() != null) {
            return DimensionScore.builder()
                    .dimensionType(DimensionType.COMPLEXITY)
                    .source(EvaluationSource.STATIC)
                    .state(DimensionState.NOT_APPLICABLE)
                    .build();
        }
        return DimensionScore.builder()
                .dimensionType(DimensionType.COMPLEXITY)
                .source(EvaluationSource.STATIC)
                .state(DimensionState.COMPLETED)
                .subScore(report.getComplexityScore())
                .build();
    }
}
