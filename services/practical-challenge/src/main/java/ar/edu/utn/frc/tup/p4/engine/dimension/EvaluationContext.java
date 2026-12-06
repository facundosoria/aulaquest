package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import lombok.Builder;
import lombok.Value;

/**
 * Everything an {@link Evaluator} needs to score its dimension for one
 * solution. Either input may be {@code null}: the static report is
 * {@code null} when no analyzer applies, and the runner result is
 * {@code null} while the dynamic dimensions are still
 * {@link DimensionState#PENDING_SANDBOX}.
 */
@Value
@Builder
@SuppressWarnings("PMD.CommentSize")
public class EvaluationContext {

    /**
     * Result of the static analysis, or {@code null} if no analyzer
     * applies to this solution's language.
     */
    private final StaticAnalysisReport staticAnalysisReport;

    /**
     * Raw outcome of the runner call, or {@code null} if it has not
     * completed (sandbox down or timed out).
     */
    private final RunnerResult runnerResult;

    /**
     * Result of the configurable criteria block, or {@code null} when the rubric has none.
     */
    private final CriteriaReport criteriaReport;
}
