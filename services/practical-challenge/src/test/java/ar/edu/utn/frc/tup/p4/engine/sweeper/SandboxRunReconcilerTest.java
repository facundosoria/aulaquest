package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What one read of a run concludes in each schema, and how a run that failed inside the sandbox is
 * closed. A dead run is terminal and is closed as an environment failure, never as a retry that ran
 * out of attempts.
 */
class SandboxRunReconcilerTest {

    private static final String RUN_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final SandboxResultClient resultClient = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private final SandboxClientProperties clientProperties = new SandboxClientProperties();

    private SandboxRunReconciler reconciler(String schema) {
        clientProperties.setResultSchema(schema);
        return new SandboxRunReconciler(resultClient, new SandboxResultAdapter(), processor, clientProperties);
    }

    private static PendingRun run() {
        return new PendingRun(UUID.randomUUID(), "attempt-1", RUN_ID, 0, Instant.parse("2026-09-27T12:00:00Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INTERNAL_ERROR", "INFRA_ERROR"})
    void aGradingJobRunThatFailedInsideTheSandboxIsTerminal(String status) {
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob(status));

        assertEquals(SandboxRunReconciler.Outcome.TERMINAL_FAILURE, reconciler("grading-job").reconcile(run()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INTERNAL_ERROR", "INFRA_ERROR"})
    void aV2RunThatFailedInsideTheSandboxIsTerminal(String status) {
        when(resultClient.fetchNormalizedResult(RUN_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder().schemaVersion(1).status(status).build());

        assertEquals(SandboxRunReconciler.Outcome.TERMINAL_FAILURE, reconciler("v2").reconcile(run()));
    }

    @Test
    void aV1RunThatFailedInsideTheSandboxIsTerminal() {
        when(resultClient.fetchResult(RUN_ID)).thenReturn(SandboxExecutionResultPayload.builder()
                .status("INTERNAL_ERROR").build());

        assertEquals(SandboxRunReconciler.Outcome.TERMINAL_FAILURE, reconciler("v1").reconcile(run()));
    }

    @Test
    void aRunStillQueuedOrRunningIsWaitedFor() {
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("QUEUED"), gradingJob("RUNNING"));

        assertEquals(SandboxRunReconciler.Outcome.WAIT, reconciler("grading-job").reconcile(run()));
        assertEquals(SandboxRunReconciler.Outcome.WAIT, reconciler("grading-job").reconcile(run()));
    }

    @Test
    void aRunThatCannotBeReadRightNowIsWaitedFor() {
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenThrow(new SandboxResultUnavailableException("down"));

        assertEquals(SandboxRunReconciler.Outcome.WAIT, reconciler("grading-job").reconcile(run()));
    }

    @Test
    void aRunThatFailedInsideTheSandboxIsClosedAsAnEnvironmentFailureNotAsAnExhaustedRetry() {
        reconciler("grading-job").finalizeTerminalFailure(run());

        ArgumentCaptor<SandboxResult> closed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(closed.capture());
        assertEquals(RUN_ID, closed.getValue().getSandboxExecutionId());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, closed.getValue().getUngradedReason());
        assertTrue(closed.getValue().getUngradedFeedback().contains("Error del entorno"));
    }

    @Test
    void closingATerminalFailureNeverHandsTheSolutionToTheSandboxAgain() {
        SandboxRunReconciler reconciler = reconciler("grading-job");

        reconciler.finalizeTerminalFailure(run());

        verify(resultClient, never()).fetchGradingJobResult(any());
    }

    private SandboxGradingJobPayload gradingJob(String status) {
        SandboxGradingJobPayload body = new SandboxGradingJobPayload();
        body.setStatus(status);
        return body;
    }
}
