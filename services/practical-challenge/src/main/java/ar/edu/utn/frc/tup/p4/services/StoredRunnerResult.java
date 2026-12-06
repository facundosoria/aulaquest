package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads the raw runner outcome retained with an execution.
 *
 * <p>{@link RunnerResult} has no deserialization contract, so the stored JSON is read into this
 * mirror and rebuilt through the factory that produced it. A sandbox run is rebuilt with
 * {@link RunnerResult#fromSandbox(String, List, BigDecimal, List)}, which keeps the weighted
 * correctness, the suite outcomes and the disabled performance flag a remote adapter reports; a
 * local run is rebuilt with {@link RunnerResult#of(String, List)}, which keeps its calibrated
 * timing. The stored aggregate metrics are recomputed by the factory because they are derived from
 * the cases, so nothing a criterion reads is invented here. Only a contradictory shape, one no
 * adapter produces, is refused.
 *
 * @param compilationError compiler output, or null when it compiled
 * @param cases every case the run reported
 * @param metrics stored aggregate metrics, kept for audit
 * @param correctnessScore runner score, or null
 * @param performanceApplicable whether timing is calibrated
 * @param suites outcomes of the suites the run reported
 * @param components results of the components of a multi-component run, absent for any other run
 */
@SuppressWarnings("PMD.CommentSize")
public record StoredRunnerResult(
        String compilationError,
        List<Case> cases,
        Metrics metrics,
        BigDecimal correctnessScore,
        boolean performanceApplicable,
        List<SuiteOutcome> suites,
        List<ComponentOutcome> components) {

    /** Reader of the retained JSON, the same shape Jackson wrote. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Reads a retained outcome without trusting its content.
     * @param raw stored JSON, or null/blank when the execution had no outcome
     * @return the retained outcome, or empty when it is absent or unreadable
     */
    public static Optional<StoredRunnerResult> read(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JSON.readValue(raw, StoredRunnerResult.class));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * Rebuilds the runner outcome through the factory that owns its shape.
     * @return the runner outcome, or empty when the stored facts contradict every factory
     */
    public Optional<RunnerResult> toRunnerResult() {
        List<CaseResult> restored = cases == null ? List.of() : cases.stream().map(Case::toCaseResult).toList();
        List<SuiteOutcome> restoredSuites = suites == null ? List.of() : List.copyOf(suites);
        List<ComponentOutcome> restoredComponents = components == null ? List.of() : components;
        if (restoredSuites.stream().anyMatch(Objects::isNull) || restoredComponents.stream().anyMatch(Objects::isNull)) {
            return Optional.empty();
        }
        try {
            return performanceApplicable
                    ? local(restored, restoredSuites)
                    : Optional.of(RunnerResult.fromSandbox(compilationError, restored, correctnessScore, restoredSuites,
                            restoredComponents));
        } catch (IllegalArgumentException inconsistent) {
            return Optional.empty();
        }
    }

    /**
     * A run with calibrated timing is a local one, and the local factory never carries a weighted
     * score: an outcome with both is not a shape any adapter writes, so it is not rebuilt.
     * @param restored cases in the engine's own terms
     * @param restoredSuites outcomes of the suites the run reported
     * @return the local outcome, or empty when it also carries a remote score
     */
    private Optional<RunnerResult> local(List<CaseResult> restored, List<SuiteOutcome> restoredSuites) {
        if (correctnessScore != null) {
            return Optional.empty();
        }
        return Optional.of(RunnerResult.of(compilationError, restored).withSuites(restoredSuites));
    }

    /**
     * One stored case, with its failure details.
     * @param caseId logical case identity
     * @param suite suite that owns it
     * @param visibility who may see it
     * @param passed whether it passed
     * @param notExecuted whether the runner skipped it
     * @param ignored whether the suite declared it ignored
     * @param executionTimeMs measured duration
     * @param timeUnknown whether the duration is unknown
     * @param ramKb measured memory, or null
     * @param timedOut whether it timed out
     * @param displayName label shown to the student, or null
     * @param failureKind reason of the failure, or null
     * @param exceptionType exception reported, or null
     * @param errorFile file of the error, or null
     * @param errorMethod method of the error, or null
     * @param errorLine line of the error, or null
     */
    public record Case(String caseId, String suite, SuiteVisibility visibility, boolean passed,
            boolean notExecuted, boolean ignored, long executionTimeMs, boolean timeUnknown, Long ramKb,
            boolean timedOut, String displayName, CaseFailureKind failureKind, String exceptionType,
            String errorFile, String errorMethod, Integer errorLine) {

        private CaseResult toCaseResult() {
            return CaseResult.builder()
                    .caseId(caseId)
                    .suite(suite)
                    .visibility(visibility)
                    .passed(passed)
                    .notExecuted(notExecuted)
                    .ignored(ignored)
                    .executionTimeMs(executionTimeMs)
                    .timeUnknown(timeUnknown)
                    .ramKb(ramKb)
                    .timedOut(timedOut)
                    .displayName(displayName)
                    .failureKind(failureKind)
                    .exceptionType(exceptionType)
                    .errorFile(errorFile)
                    .errorMethod(errorMethod)
                    .errorLine(errorLine)
                    .build();
        }
    }

    /**
     * Stored aggregate metrics, kept for audit.
     * @param avgExecutionTimeMs average duration, or null
     * @param avgRamKb average memory, or null
     * @param timedOutCount timed-out cases
     */
    public record Metrics(BigDecimal avgExecutionTimeMs, BigDecimal avgRamKb, int timedOutCount) { }
}
