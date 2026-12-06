package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeCopies;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvaluator;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.InvalidSandboxResultException;
import ar.edu.utn.frc.tup.p4.engine.kafka.ResultSchema;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionNotice;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionStatus;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Receives the sandbox notices that belong to a teacher re-correction and closes those rows. It is the
 * only place where a re-correction leaves {@code PENDING} from the sandbox side, and it writes only
 * {@code attempt_regrades}. A notice that is not a re-correction is not handled here and follows the
 * ordinary correction path unchanged.
 *
 * <p>Only the grading-job result schema carries a re-correction; another configured schema closes the
 * row as ERROR with {@link AttemptRegrade#UNSUPPORTED_RESULT_SCHEMA}, so it never waits forever.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class RegradeResultHandler {

    /** Re-corrections, to find the owner of an execution and to read the row. */
    private final AttemptRegradeRepository regrades;

    /** Fetches the grading-job answer of a run. */
    private final SandboxResultClient resultClient;

    /** Converts the sandbox answer to the engine's terms. */
    private final SandboxResultAdapter adapter;

    /** Sandbox client settings, which name the configured result schema. */
    private final SandboxClientProperties clientProperties;

    /** Rebuilds the copy and its rubric from the stored row. */
    private final RegradeCopies copies;

    /** Grades the copy and closes the row. */
    private final RegradeEvaluator evaluator;

    /** Keeps what the run measured for a consumer that needs more than the quality; null when absent. */
    private RegradeEvidenceRecorder evidenceRecorder;

    /**
     * Wires the recorder of what the run measured, absent when no consumer needs it.
     * @param recorder the recorder
     */
    @Autowired(required = false)
    public void setEvidenceRecorder(RegradeEvidenceRecorder recorder) {
        this.evidenceRecorder = recorder;
    }

    /**
     * Handles a notice if its execution belongs to a re-correction. A result that arrives before the
     * dispatch stored its execution id is recognized by the {@code regrade:<id>} correlation key and
     * binds that id; only a row with a registered snapshot is accepted this way, and a row that already
     * closed or that already bound another execution is left alone.
     * @param notice the sandbox notice, already parsed
     * @return true if the execution is a re-correction, so the notice must not reach the correction path
     */
    public boolean handleIfRegrade(SandboxExecutionNotice notice) {
        if (notice == null || notice.getExecutionId() == null) {
            return false;
        }
        Optional<AttemptRegrade> owned = regrades.findBySandboxExecution(notice.getExecutionId());
        boolean correlated = owned.isEmpty();
        if (correlated) {
            UUID regradeId = regradeIdOf(notice.getAttemptId());
            if (regradeId == null) {
                return false;
            }
            owned = regrades.findByRegradeId(regradeId);
            if (owned.isEmpty()) {
                return false;
            }
        }
        AttemptRegrade regrade = owned.get();
        if (correlated && !hasRegisteredSnapshot(regrade.snapshot())) {
            log.warn("Re-correction {} has no registered snapshot; the notice is not claimed",
                    regrade.regradeId());
            return false;
        }
        if (regrade.status() != RegradeStatus.PENDING) {
            log.info("Notice ignored: re-correction {} is already closed", regrade.regradeId());
            return true;
        }
        if (correlated && !regrades.bindSandboxExecution(regrade.regradeId(), notice.getExecutionId())) {
            log.warn("Re-correction {}: run {} does not match the execution already bound to it; notice ignored",
                    regrade.regradeId(), notice.getExecutionId());
            return true;
        }
        Optional<RegradeOutcome> outcome = outcomeOf(regrade, notice);
        outcome.ifPresent(finished -> evaluator.finish(regrade.regradeId(), finished));
        return true;
    }

    private static boolean hasRegisteredSnapshot(RegradeSnapshot snapshot) {
        return snapshot != null && snapshot.repository() != null && !snapshot.repository().isBlank()
                && snapshot.sha() != null && !snapshot.sha().isBlank();
    }

    private static UUID regradeIdOf(String correlationKey) {
        if (correlationKey == null || !correlationKey.startsWith(SandboxRegradeRunner.CORRELATION_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(correlationKey.substring(SandboxRegradeRunner.CORRELATION_PREFIX.length()));
        } catch (IllegalArgumentException notARegrade) {
            return null;
        }
    }

    private Optional<RegradeOutcome> outcomeOf(AttemptRegrade regrade, SandboxExecutionNotice notice) {
        if (notice.getStatus() != SandboxExecutionStatus.COMPLETED) {
            return Optional.of(RegradeOutcome.failed(notice.getStatus().name(), regrade.snapshot()));
        }
        if (ResultSchema.of(clientProperties.getResultSchema()) != ResultSchema.GRADING_JOB) {
            return Optional.of(RegradeOutcome.failed(AttemptRegrade.UNSUPPORTED_RESULT_SCHEMA, regrade.snapshot()));
        }
        String executionId = notice.getExecutionId();
        SandboxGradingJobPayload body;
        try {
            body = resultClient.fetchGradingJobResult(executionId);
        } catch (SandboxResultUnavailableException notReady) {
            log.warn("Re-correction {}: run {} is not readable yet; it stays pending", regrade.regradeId(),
                    executionId);
            return Optional.empty();
        }
        SandboxResult result;
        try {
            result = adapter.toResultGradingJob(executionId, body);
        } catch (SandboxResultUnavailableException notFinished) {
            log.warn("Re-correction {}: run {} has not finished; it stays pending", regrade.regradeId(), executionId);
            return Optional.empty();
        } catch (InvalidSandboxResultException invalid) {
            log.warn("Re-correction {}: the answer of run {} is invalid", regrade.regradeId(), executionId, invalid);
            return Optional.of(RegradeOutcome.failed(AttemptRegrade.SANDBOX_RESULT_INVALID, regrade.snapshot()));
        }
        if (!result.isGraded()) {
            return Optional.of(RegradeOutcome.failed(AttemptRegrade.SANDBOX_NOT_GRADED, regrade.snapshot()));
        }
        List<SourceFile> copy = copies.copyOf(regrade);
        if (evidenceRecorder != null) {
            evidenceRecorder.record(regrade.regradeId(), copies.attemptOf(regrade), copy, result.getRunnerResult());
        }
        RegradeOutcome outcome = evaluator.evaluate(copy, copies.profileOf(regrade),
                result.getRunnerResult(), result.getTestsTotal(), copies.challengeOf(regrade),
                copies.bugFixReferencesOf(regrade), copies.refactoringReferencesOf(regrade));
        if (evidenceRecorder != null && outcome.typeGateMet() != null) {
            evidenceRecorder.recordTypeGate(regrade.regradeId(), outcome.typeGateMet());
        }
        return Optional.of(outcome);
    }
}
