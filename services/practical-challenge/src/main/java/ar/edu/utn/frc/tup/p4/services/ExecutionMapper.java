package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps the sandbox run behind an evaluation to the execution entities. An
 * execution whose {@link RunnerResult} is not known yet is {@code WAITING};
 * one with a result is {@code DONE}. The test results never carry the
 * expected output of a case, only whether it passed.
 */
@Slf4j
@Component
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ExecutionMapper {

    /**
     * Serializes the raw runner outcome retained for durable evaluation.
     */
    private static final JsonMapper RAW_JSON = JsonMapper.builder().build();

    /**
     * Length of the {@code test_method} column, where the case id is stored.
     */
    static final int TEST_METHOD_LENGTH = 70;

    /**
     * Characters of a long case id kept before the hash suffix.
     */
    private static final int KEPT_PREFIX_LENGTH = 61;

    /**
     * Separates the class from the method in a JUnit case id.
     */
    private static final char CLASS_METHOD_SEPARATOR = '#';

    /**
     * Separator between the kept prefix and the hash suffix.
     */
    private static final String HASH_SEPARATOR = "-";

    /**
     * Zero-padded hexadecimal form of the hash suffix, 8 digits.
     */
    private static final String HASH_FORMAT = "%08x";

    /**
     * Note left on a case that ran out of time.
     */
    private static final String TIMED_OUT_MESSAGE = "The case exceeded the time budget of the sandbox.";

    /**
     * Note left on a case that failed without revealing the expected output.
     */
    private static final String MISMATCH_MESSAGE = "The output did not match the expected one.";

    /**
     * Builds the execution of an evaluation. It is a submission run. The
     * averages of the run are stored as whole milliseconds and kilobytes.
     * @param attempt the attempt the run belongs to
     * @param runnerResult the raw outcome, or null while the sandbox has not answered
     * @param now the creation time
     * @return the execution, not persisted yet; its id is the run's correlation id
     */
    public ExecutionEntity toExecution(AttemptEntity attempt, RunnerResult runnerResult, Instant now) {
        boolean hasCases = runnerResult != null && runnerResult.totalCount() > 0;
        return ExecutionEntity.builder()
                .attempt(attempt)
                .type(ExecutionType.SUBMIT)
                .status(runnerResult == null ? ExecutionStatus.WAITING : ExecutionStatus.DONE)
                .ramUsage(hasCases ? whole(runnerResult.getMetrics().getAvgRamKb()) : null)
                .executionTime(hasCases ? whole(runnerResult.getMetrics().getAvgExecutionTimeMs()) : null)
                .creationDatetime(now)
                .cheatingSuspected(false)
                .build();
    }

    /**
     * Closes a waiting execution with the sandbox's answer.
     * @param execution the waiting execution
     * @param runnerResult the raw outcome of the run
     * @param sandboxExecutionId the id the sandbox gave the run, or null
     */
    public void applyRunnerResult(ExecutionEntity execution, RunnerResult runnerResult, String sandboxExecutionId) {
        boolean hasCases = runnerResult.totalCount() > 0;
        execution.applyResult(ExecutionStatus.DONE,
                hasCases ? whole(runnerResult.getMetrics().getAvgRamKb()) : null,
                hasCases ? whole(runnerResult.getMetrics().getAvgExecutionTimeMs()) : null);
        if (sandboxExecutionId != null) {
            execution.recordSandboxExecutionId(sandboxExecutionId);
        }
        retainRunnerResult(execution, runnerResult);
    }

    /**
     * Retains the raw outcome of the run once, so a criterion can be measured later from the
     * original fact instead of reconstructed evidence. The first capture wins and a serialization
     * problem never fails the correction.
     * @param execution the execution that owns the outcome, or null
     * @param runnerResult the raw outcome, or null while it is unknown
     * @return true when it was stored now
     */
    public boolean retainRunnerResult(ExecutionEntity execution, RunnerResult runnerResult) {
        if (execution == null || runnerResult == null) {
            return false;
        }
        try {
            return execution.recordRunnerResult(RAW_JSON.writeValueAsString(runnerResult));
        } catch (RuntimeException unserializable) {
            log.warn("Runner outcome of execution {} was not retained ({})",
                    execution.getId(), unserializable.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Closes an execution whose run cannot be graded, so it stops being {@code WAITING}.
     * It has no metrics: nothing was measured.
     * @param execution the waiting execution, or null if the correction has none
     */
    public void closeNotGraded(ExecutionEntity execution) {
        if (execution != null) {
            execution.applyResult(ExecutionStatus.DONE, null, null);
        }
    }

    /**
     * Undoes {@link #closeNotGraded(ExecutionEntity)} for a correction that goes back to waiting
     * for the sandbox. The run id, if the execution has one, is kept: that run may still deliver.
     * @param execution the closed execution, or null if the correction has none
     */
    public void reopen(ExecutionEntity execution) {
        if (execution != null) {
            execution.applyResult(ExecutionStatus.WAITING, null, null);
        }
    }

    /**
     * Builds one result row per case the sandbox ran.
     * @param execution the execution the rows belong to
     * @param runnerResult the raw outcome, or null while the sandbox has not answered
     * @return the test results, not persisted yet; empty if nothing ran
     */
    public List<TestExecutionEntity> toTestExecutions(ExecutionEntity execution, RunnerResult runnerResult) {
        if (runnerResult == null) {
            return List.of();
        }
        List<TestExecutionEntity> tests = new ArrayList<>();
        for (CaseResult caseResult : runnerResult.getCases()) {
            tests.add(toTestExecution(execution, caseResult));
        }
        return tests;
    }

    /**
     * Fits a case id in the {@code test_method} column. An id that does not
     * fit keeps its first characters and ends with a hash of the whole id,
     * so the result is the same on every run and two long ids stay apart.
     * @param caseId the class or method name of a case
     * @return the name, or its deterministic shortened form
     */
    String fitCaseId(String caseId) {
        if (caseId.length() <= TEST_METHOD_LENGTH) {
            return caseId;
        }
        return caseId.substring(0, KEPT_PREFIX_LENGTH) + HASH_SEPARATOR + String.format(HASH_FORMAT, caseId.hashCode());
    }

    private TestExecutionEntity toTestExecution(ExecutionEntity execution, CaseResult caseResult) {
        String caseId = caseResult.getCaseId();
        int split = caseId.lastIndexOf(CLASS_METHOD_SEPARATOR);
        String className = split < 0 ? null : caseId.substring(0, split);
        String methodName = split < 0 ? caseId : caseId.substring(split + 1);
        String fittedMethod = fitCaseId(methodName);
        String fittedClass = className == null ? null : fitCaseId(className);
        return TestExecutionEntity.builder()
                .execution(execution)
                .testClassname(fittedClass)
                .testMethod(fittedMethod)
                .time((float) caseResult.getExecutionTimeMs())
                .passed(caseResult.isPassed())
                .errorMessage(caseResult.isTimedOut() ? TIMED_OUT_MESSAGE : null)
                .failureMessage(failureMessage(caseResult, fittedMethod.equals(methodName)
                        && (className == null || className.equals(fittedClass))))
                .build();
    }

    private String failureMessage(CaseResult caseResult, boolean idFits) {
        List<String> parts = new ArrayList<>();
        if (!idFits) {
            parts.add("caseId: " + caseResult.getCaseId());
        }
        if (!caseResult.isPassed() && !caseResult.isTimedOut()) {
            parts.add(MISMATCH_MESSAGE);
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    /**
     * Rounds an averaged metric to a whole number. A metric nobody measured stays
     * {@code null}: it is stored as unknown, never as zero.
     * @param value the average, or null if it was not measured
     * @return the rounded value, or null
     */
    private Long whole(BigDecimal value) {
        return value == null ? null : value.setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
