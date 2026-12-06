package ar.edu.utn.frc.tup.p4.engine.completion;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.aggregation.AggregationOutcome;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationContext;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.dimension.Evaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackInput;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import java.util.List;

/**
 * Finalizer of an evaluation: turns the static analysis and, when it is
 * available, the runner's raw outcome into the domain {@link EngineResult}.
 * It is the single place where scores are aggregated, so every transport
 * to the sandbox (inline today, asynchronous later) shares the same
 * aggregation and only differs in when it calls {@link #complete} or
 * {@link #pending}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EvaluationCompletionService {

    /**
     * Turns raw dimension scores into the weighted result and quality.
     */
    private final QualityAggregator qualityAggregator;

    /**
     * Builds the student-facing feedback.
     */
    private final FeedbackGenerator feedbackGenerator;

    /**
     * One evaluator per {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType}.
     */
    private final List<Evaluator> evaluators;

    /**
     * Creates the finalizer with its collaborators.
     * @param aggregator turns raw scores into the weighted result
     * @param generator builds the student-facing feedback
     * @param dimensionEvaluators one evaluator per dimension
     */
    public EvaluationCompletionService(QualityAggregator aggregator, FeedbackGenerator generator,
            List<Evaluator> dimensionEvaluators) {
        this.qualityAggregator = aggregator;
        this.feedbackGenerator = generator;
        this.evaluators = List.copyOf(dimensionEvaluators);
    }

    /**
     * Finalizes an evaluation whose runner outcome is known.
     * @param staticReport the static analysis, or null if none applies
     * @param profile the rubric to score against
     * @param runnerResult the raw outcome of the sandbox run
     * @param testsTotal how many test cases were requested
     * @return COMPLETED, or NO_COMPILE if the solution did not compile
     */
    public EngineResult complete(StaticAnalysisReport staticReport, EvaluationProfile profile,
            RunnerResult runnerResult, int testsTotal) {
        return complete(staticReport, null, profile, runnerResult, testsTotal);
    }

    /**
     * Finalizes an evaluation whose runner outcome is known, with the result of the criteria block.
     * @param staticReport the static analysis, or null if none applies
     * @param criteriaReport the criteria block, or null if the rubric has none
     * @param profile the rubric to score against
     * @param runnerResult the raw outcome of the sandbox run
     * @param testsTotal how many test cases were requested
     * @return COMPLETED, or NO_COMPILE if the solution did not compile
     */
    public EngineResult complete(StaticAnalysisReport staticReport, CriteriaReport criteriaReport,
            EvaluationProfile profile, RunnerResult runnerResult, int testsTotal) {
        if (runnerResult.hasCompilationError()) {
            return noCompileResult(staticReport, criteriaReport, profile, runnerResult, testsTotal);
        }
        return completedResult(staticReport, criteriaReport, profile, runnerResult, testsTotal);
    }

    /**
     * Finalizes an evaluation whose dynamic dimensions are not known yet:
     * the static ones are scored and the sandbox ones stay pending.
     * @param staticReport the static analysis, or null if none applies
     * @param profile the rubric to score against
     * @param testsTotal how many test cases were requested
     * @return the PARTIAL_PENDING evaluation
     */
    public EngineResult pending(StaticAnalysisReport staticReport, EvaluationProfile profile, int testsTotal) {
        return pending(staticReport, null, profile, testsTotal);
    }

    /**
     * Finalizes an evaluation whose dynamic dimensions are not known yet, with the result of the criteria block.
     * @param staticReport the static analysis, or null if none applies
     * @param criteriaReport the criteria block, or null if the rubric has none
     * @param profile the rubric to score against
     * @param testsTotal how many test cases were requested
     * @return the PARTIAL_PENDING evaluation
     */
    public EngineResult pending(StaticAnalysisReport staticReport, CriteriaReport criteriaReport,
            EvaluationProfile profile, int testsTotal) {
        EvaluationContext context = EvaluationContext.builder().staticAnalysisReport(staticReport)
                .criteriaReport(criteriaReport).build();
        List<DimensionScore> scores = scoresOf(context, profile);
        AggregationOutcome outcome = qualityAggregator.aggregate(scores, profile);

        List<FeedbackItem> feedbackItems = feedbackGenerator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.PARTIAL_PENDING)
                .dimensionResults(outcome.getDimensionResults())
                .staticReport(staticReport)
                .testsTotal(testsTotal)
                .build());

        return EngineResult.builder()
                .status(EngineResultStatus.PARTIAL_PENDING)
                .dimensionResults(outcome.getDimensionResults())
                .feedback(messagesOf(feedbackItems))
                .feedbackItems(feedbackItems)
                .testsTotal(testsTotal)
                .staticReport(staticReport)
                .criteriaReport(criteriaReport)
                .build();
    }

    private List<DimensionScore> scoresOf(EvaluationContext context, EvaluationProfile profile) {
        return evaluators.stream().filter(evaluator -> evaluator.appliesTo(profile))
                .map(evaluator -> evaluator.evaluate(context)).toList();
    }

    private EngineResult noCompileResult(StaticAnalysisReport staticReport, CriteriaReport criteriaReport,
            EvaluationProfile profile,
            RunnerResult runnerResult, int testsTotal) {
        List<DimensionResult> staticResults = staticDimensionResults(staticReport, criteriaReport, profile);
        String compilationError = runnerResult.getCompilationError();

        List<FeedbackItem> feedbackItems = feedbackGenerator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE)
                .dimensionResults(staticResults)
                .staticReport(staticReport)
                .testsTotal(testsTotal)
                .compilationError(compilationError)
                .build());

        boolean byComponent = !runnerResult.getComponents().isEmpty();
        return EngineResult.builder()
                .status(EngineResultStatus.NO_COMPILE)
                .verdict(Verdict.NOT_PASSED)
                .dimensionResults(byComponent
                        ? dimensionsWithCorrectness(staticReport, criteriaReport, profile, runnerResult) : staticResults)
                .feedback(messagesOf(feedbackItems))
                .feedbackItems(feedbackItems)
                .testsTotal(testsTotal)
                .testsPassed(byComponent ? 0 : null)
                .compilationError(compilationError)
                .staticReport(staticReport)
                .criteriaReport(criteriaReport)
                .runnerResult(runnerResult)
                .build();
    }

    /**
     * The dimensions of a multi-component run in which nothing compiled. The correction still closes without
     * quality; the correctness dimension, scored 0, is what carries the result of each component to a reader.
     * @param staticReport the static analysis, or null if none applies
     * @param criteriaReport the criteria block, or null if the rubric has none
     * @param profile the rubric to score against
     * @param runnerResult the raw outcome of the sandbox run
     * @return the static dimensions and correctness
     */
    private List<DimensionResult> dimensionsWithCorrectness(StaticAnalysisReport staticReport,
            CriteriaReport criteriaReport, EvaluationProfile profile, RunnerResult runnerResult) {
        EvaluationContext context = EvaluationContext.builder().staticAnalysisReport(staticReport)
                .criteriaReport(criteriaReport).runnerResult(runnerResult).build();
        List<DimensionScore> scores = evaluators.stream()
                .filter(evaluator -> evaluator.appliesTo(profile))
                .filter(evaluator -> evaluator.source() == EvaluationSource.STATIC
                        || evaluator.dimensionType() == DimensionType.CORRECTNESS)
                .map(evaluator -> evaluator.evaluate(context))
                .toList();
        return qualityAggregator.aggregate(scores, profile).getDimensionResults();
    }

    private List<String> messagesOf(List<FeedbackItem> items) {
        return items.stream().map(FeedbackItem::message).toList();
    }

    private List<DimensionResult> staticDimensionResults(StaticAnalysisReport staticReport,
            CriteriaReport criteriaReport, EvaluationProfile profile) {
        EvaluationContext context = EvaluationContext.builder().staticAnalysisReport(staticReport)
                .criteriaReport(criteriaReport).build();
        List<DimensionScore> staticScores = evaluators.stream()
                .filter(evaluator -> evaluator.appliesTo(profile))
                .filter(evaluator -> evaluator.source() == EvaluationSource.STATIC)
                .map(evaluator -> evaluator.evaluate(context))
                .toList();
        return qualityAggregator.aggregate(staticScores, profile).getDimensionResults();
    }

    private EngineResult completedResult(StaticAnalysisReport staticReport, CriteriaReport criteriaReport,
            EvaluationProfile profile, RunnerResult runnerResult, int testsTotal) {
        EvaluationContext context = EvaluationContext.builder()
                .staticAnalysisReport(staticReport)
                .criteriaReport(criteriaReport)
                .runnerResult(runnerResult)
                .build();
        List<DimensionScore> scores = scoresOf(context, profile);
        AggregationOutcome outcome = qualityAggregator.aggregate(scores, profile);

        int testsPassed = (int) runnerResult.passedCount();
        Verdict verdict = outcome.getQuality() == null ? null
                : outcome.isCorrectnessCapped() ? Verdict.NOT_PASSED : Verdict.PASSED;
        List<FeedbackItem> feedbackItems = feedbackGenerator.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.COMPLETED)
                .dimensionResults(outcome.getDimensionResults())
                .staticReport(staticReport)
                .testsPassed(testsPassed)
                .testsTotal(testsTotal)
                .runnerResult(runnerResult)
                .correctnessCapped(outcome.isCorrectnessCapped())
                .correctnessMinimum(profile.getCorrectnessThreshold())
                .build());

        return EngineResult.builder()
                .status(EngineResultStatus.COMPLETED)
                .quality(outcome.getQuality())
                .verdict(verdict)
                .dimensionResults(outcome.getDimensionResults())
                .feedback(messagesOf(feedbackItems))
                .feedbackItems(feedbackItems)
                .testsTotal(testsTotal)
                .testsPassed(testsPassed)
                .staticReport(staticReport)
                .criteriaReport(criteriaReport)
                .runnerResult(runnerResult)
                .build();
    }
}
