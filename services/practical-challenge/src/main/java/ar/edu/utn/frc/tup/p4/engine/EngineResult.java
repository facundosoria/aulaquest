package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.util.List;

/**
 * Domain result of one evaluation, produced by {@link EngineService}.
 * It carries no JPA entity: persisting it into
 * {@code EngineCorrectionEntity} and
 * {@code CorrectionDimensionEntity} is Phase 2's job, once the
 * persistence schema is merged into {@code develop}.
 */
@Value
@Builder(toBuilder = true)
@SuppressWarnings("PMD.CommentSize")
public class EngineResult {

    /**
     * Overall outcome of the evaluation.
     */
    private final EngineResultStatus status;

    /**
     * Overall quality, 0-100. {@code null} unless {@code status} is
     * {@link EngineResultStatus#COMPLETED}.
     */
    private final BigDecimal quality;

    /**
     * Suggested pass/fail reading. {@code null} unless {@code status}
     * is {@link EngineResultStatus#COMPLETED}.
     */
    private final Verdict verdict;

    /**
     * Weighted result of every dimension that was scored.
     */
    private final List<DimensionResult> dimensionResults;

    /**
     * Student-facing feedback, most impactful first.
     */
    private final List<String> feedback;

    /**
     * How many test cases were requested.
     */
    private final int testsTotal;

    /**
     * How many test cases passed. {@code null} while that is still
     * unknown (the solution did not compile, or the sandbox has not
     * answered yet).
     */
    private final Integer testsPassed;

    /**
     * The compiler's error output. {@code null} unless {@code status}
     * is {@link EngineResultStatus#NO_COMPILE}.
     */
    private final String compilationError;

    /**
     * Static analysis the evaluation was based on, or {@code null} if no
     * analyzer applies. Internal evidence for persistence: it is never
     * part of what the student sees.
     */
    private final StaticAnalysisReport staticReport;

    /**
     * Raw outcome of the sandbox run, or {@code null} while it is unknown.
     * Internal evidence for persistence: it is never part of what the
     * student sees.
     */
    private final RunnerResult runnerResult;

    /** Immutable template commit used for this evaluation, when a baseline gate applies. */
    private final String evaluatedTemplateCommitSha;

    /** Immutable tests commit used for this evaluation, when a baseline gate applies. */
    private final String evaluatedTestsCommitSha;

    /** Exact reference run selected before evaluation started. */
    private final String evaluatedBaselineId;

    /** Exact refactoring reference run selected before evaluation started. */
    private final String evaluatedRefactoringBaselineId;

    /** Deterministic refactoring evidence, persisted with the correction; null for other modalities. */
    private final String refactoringEvidence;

    /**
     * Whether the mandatory condition of the challenge type held: every originally failing test passes and no
     * originally passing one broke (bug fixing under the no-regression rule), or behavior is preserved and the
     * pinned policy is met (refactoring). It is also false for any challenge type whose submission equals the
     * starting tree (feedback category {@code NO_CHANGES}). Null when no gate applies or none was recorded.
     */
    private final Boolean typeGateMet;

    /**
     * Result of the configurable criteria block, or {@code null} when the rubric has none. Internal evidence
     * for persistence.
     */
    private final CriteriaReport criteriaReport;

    /**
     * The same feedback as {@link #feedback}, structured: each item says where
     * it comes from, how severe it is and, when it can, the file, method and
     * line it points at. Student-safe: it never carries an expected value.
     */
    @Builder.Default
    private final List<FeedbackItem> feedbackItems = List.of();
}
