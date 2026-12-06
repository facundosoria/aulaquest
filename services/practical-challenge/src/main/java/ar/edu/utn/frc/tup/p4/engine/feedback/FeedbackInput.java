package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * Everything {@link FeedbackGenerator} needs to build the feedback for
 * one evaluation, bundled so the generator exposes a single-parameter
 * method despite the number of inputs involved.
 */
@Value
@Builder
public class FeedbackInput {

    /**
     * Overall outcome of the evaluation.
     */
    private final EngineResultStatus status;

    /**
     * Weighted result of every dimension that was scored.
     */
    private final List<DimensionResult> dimensionResults;

    /**
     * Static analysis report, or {@code null} if no analyzer applies.
     */
    private final StaticAnalysisReport staticReport;

    /**
     * How many test cases passed, or {@code null} while unknown.
     */
    private final Integer testsPassed;

    /**
     * How many test cases were requested.
     */
    private final int testsTotal;

    /**
     * The compiler's error output, or {@code null} if it compiled.
     */
    private final String compilationError;

    /**
     * Outcome of the sandbox run, with the result of every case, or
     * {@code null} while it is unknown.
     */
    private final RunnerResult runnerResult;

    /**
     * Whether correctness stayed under the profile minimum, so the other
     * dimensions add nothing to the grade.
     */
    private final boolean correctnessCapped;

    /**
     * The minimum correctness the profile asks for, 0-100; null when the
     * evaluation has none to report.
     */
    private final java.math.BigDecimal correctnessMinimum;
}
