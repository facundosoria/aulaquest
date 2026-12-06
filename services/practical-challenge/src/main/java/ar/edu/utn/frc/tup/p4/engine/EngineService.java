package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import java.util.List;

/**
 * Entry point of the engine core: runs the static analysis and hands the
 * same solution to the sandbox through a {@link SandboxDispatcher}, then
 * lets the {@link EvaluationCompletionService} turn what is known into a
 * domain {@link EngineResult}. It is pure logic - it never touches a JPA
 * entity, and it receives the profile already resolved.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EngineService {

    /**
     * Looks up the static analyzer for the solution's language.
     */
    private final StaticAnalyzerRegistry staticAnalyzerRegistry;

    /**
     * Aggregates the static and dynamic data into the domain result.
     */
    private final EvaluationCompletionService completionService;

    /**
     * Transport to the sandbox.
     */
    private final SandboxDispatcher sandboxDispatcher;

    /**
     * Evaluates the configurable criteria of a rubric, or {@code null} when there is no catalog.
     */
    private final CriteriaEvaluator criteriaEvaluator;

    /**
     * Creates the service with its collaborators.
     * @param registry looks up the static analyzer per language
     * @param completion aggregates the data into the domain result
     * @param dispatcher transport to the sandbox
     */
    public EngineService(StaticAnalyzerRegistry registry, EvaluationCompletionService completion,
            SandboxDispatcher dispatcher) {
        this(registry, completion, dispatcher, null);
    }

    /**
     * Creates the service with its collaborators and the evaluator of the configurable criteria.
     * @param registry looks up the static analyzer per language
     * @param completion aggregates the data into the domain result
     * @param dispatcher transport to the sandbox
     * @param criteria evaluates the criteria block of a rubric, or null if there is none
     */
    public EngineService(StaticAnalyzerRegistry registry, EvaluationCompletionService completion,
            SandboxDispatcher dispatcher, CriteriaEvaluator criteria) {
        this.staticAnalyzerRegistry = registry;
        this.completionService = completion;
        this.sandboxDispatcher = dispatcher;
        this.criteriaEvaluator = criteria;
    }

    /**
     * Evaluates one solution. The very same {@code sourceFiles} list feeds
     * the static analysis and the sandbox, so both see identical bytes.
     * @param correlationKey the attempt id, handed to the sender of the code to the sandbox
     * @param sourceFiles the solution's source files
     * @param testFiles the instructor's JUnit test sources to run against the solution
     * @param profile the rubric to score against, already resolved
     * @return the resulting domain evaluation
     */
    public EngineResult evaluate(String correlationKey, List<SourceFile> sourceFiles, List<FileContent> testFiles,
            EvaluationProfile profile) {
        return evaluate(correlationKey, sourceFiles, sourceFiles, testFiles, profile, staticAnalyzerRegistry);
    }

    /**
     * Evaluates one solution with an explicit analyzer registry. The files dispatched to the Sandbox may
     * differ from the files the static analysis reads, so a refactoring evaluation can exclude tests from
     * the metrics without changing what is executed.
     * @param correlationKey attempt identifier
     * @param sandboxFiles the files handed to the Sandbox
     * @param staticFiles the files the static analysis reads
     * @param testFiles the instructor tests
     * @param profile the rubric
     * @param registry the analyzer registry of this evaluation
     * @return the resulting evaluation
     */
    public EngineResult evaluate(String correlationKey, List<SourceFile> sandboxFiles, List<SourceFile> staticFiles,
            List<FileContent> testFiles, EvaluationProfile profile, StaticAnalyzerRegistry registry) {
        StaticAnalysisReport staticReport = staticPhase(staticFiles, profile, registry);
        CriteriaReport criteriaReport = criteriaPhase(staticFiles, profile);
        DispatchOutcome outcome = sandboxDispatcher.dispatch(correlationKey, sandboxFiles, testFiles, profile);

        return outcome.getRunnerResult()
                .map(runnerResult -> completionService.complete(staticReport, criteriaReport, profile, runnerResult,
                        runnerResult.getCases().size()))
                .orElseGet(() -> completionService.pending(staticReport, criteriaReport, profile, 0));
    }

    /**
     * Evaluates only what the engine can score on its own, for a run whose
     * sandbox answer will arrive later: the static dimensions are scored and
     * the dynamic ones stay pending. Nothing is dispatched.
     * @param sourceFiles the solution's source files
     * @param profile the rubric to score against, already resolved
     * @return the {@code PARTIAL_PENDING} evaluation
     */
    public EngineResult evaluateStatic(List<SourceFile> sourceFiles, EvaluationProfile profile) {
        return evaluateStatic(sourceFiles, profile, staticAnalyzerRegistry);
    }

    /**
     * Evaluates only what the engine can score on its own, with an explicit analyzer registry.
     * @param sourceFiles the solution's source files
     * @param profile the rubric
     * @param registry the analyzer registry of this evaluation
     * @return the {@code PARTIAL_PENDING} evaluation
     */
    public EngineResult evaluateStatic(List<SourceFile> sourceFiles, EvaluationProfile profile,
            StaticAnalyzerRegistry registry) {
        return completionService.pending(staticPhase(sourceFiles, profile, registry),
                criteriaPhase(sourceFiles, profile), profile, 0);
    }

    /**
     * Hands a solution to the sandbox without waiting for its answer.
     * @param correlationKey the attempt id, handed to the sender of the code to the sandbox
     * @param sourceFiles the solution's source files
     * @param profile the rubric being applied
     * @return the outcome; when pending it may carry the id of the sandbox run
     */
    public DispatchOutcome dispatchOnly(String correlationKey, List<SourceFile> sourceFiles, EvaluationProfile profile) {
        return sandboxDispatcher.dispatch(correlationKey, sourceFiles, List.of(), profile);
    }

    /**
     * Dispatches a stored evaluation against its captured tests commit.
     * @param correlationKey attempt identifier
     * @param sourceFiles submitted sources
     * @param profile applied rubric
     * @param testsCommitSha immutable test reference
     * @return dispatch outcome
     */
    public DispatchOutcome dispatchOnly(String correlationKey, List<SourceFile> sourceFiles,
            EvaluationProfile profile, String testsCommitSha) {
        return sandboxDispatcher.dispatch(correlationKey, sourceFiles, List.of(), profile, testsCommitSha);
    }

    /**
     * Whether the sandbox answers asynchronously.
     * @return {@code true} if the answer arrives later, as an event
     */
    public boolean isAsynchronous() {
        return sandboxDispatcher.isAsynchronous();
    }

    /**
     * Evaluates the configurable criteria of the rubric on the solution.
     * @param sourceFiles the solution's source files
     * @param profile the rubric
     * @return the report, or {@code null} if the rubric has no criteria
     */
    public CriteriaReport criteriaPhase(List<SourceFile> sourceFiles, EvaluationProfile profile) {
        if (criteriaEvaluator == null || !profile.hasCriteria()) {
            return null;
        }
        return criteriaEvaluator.evaluate(sourceFiles, profile.getLanguage(), profile.getCriteria());
    }

    /**
     * Runs the static analysis of the solution.
     * @param sourceFiles the solution's source files
     * @param profile the rubric, whose language selects the analyzer
     * @return the report, or {@code null} if no analyzer applies to the language
     */
    public StaticAnalysisReport staticPhase(List<SourceFile> sourceFiles, EvaluationProfile profile) {
        return staticPhase(sourceFiles, profile, staticAnalyzerRegistry);
    }

    /**
     * Runs the static analysis of the solution with an explicit analyzer registry.
     * @param sourceFiles the solution's source files
     * @param profile the rubric, whose language selects the analyzer
     * @param registry the analyzer registry of this evaluation
     * @return the report, or {@code null} if no analyzer applies to the language
     */
    public StaticAnalysisReport staticPhase(List<SourceFile> sourceFiles, EvaluationProfile profile,
            StaticAnalyzerRegistry registry) {
        return registry.find(profile.getLanguage())
                .map(analyzer -> analyzer.analyze(sourceFiles, profile.getStyleChecks()))
                .orElse(null);
    }
}
