package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A notice of a run of the tests against the original code of a bug-fixing
 * challenge is recorded on that run, never handed to the correction processor.
 */
class SandboxResultListenerBugFixTest {

    private static final String EXECUTION_ID = "6f0c2a1e-9b8d-4c3a-8e7f-1a2b3c4d5e6f";

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();

    private final SandboxResultClient client = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private final BugFixBaselineService baselines = mock(BugFixBaselineService.class);

    private SandboxResultListener listener;

    @BeforeEach
    void setUp() {
        SandboxClientProperties properties = new SandboxClientProperties();
        properties.setResultSchema("v1");
        listener = new SandboxResultListener(kafkaProperties, properties, new SandboxResultAdapter(), client,
                processor, mock(ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler.class));
        listener.setBugFixBaselines(baselines);
    }

    @Test
    void recordsTheResultOfACompletedRunOnTheRun() {
        when(baselines.recordSandboxAnswerByCorrelation(any(), any())).thenReturn(false);
        when(baselines.isAwaiting(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(SandboxFixtures.suiteRan(1, 1));

        listener.onEvent(event("COMPLETED"));

        ArgumentCaptor<SandboxResult> result = ArgumentCaptor.forClass(SandboxResult.class);
        verify(baselines).recordSandboxAnswer(eq(EXECUTION_ID), result.capture());
        assertEquals(EXECUTION_ID, result.getValue().getSandboxExecutionId());
        verifyNoInteractions(processor);
    }

    @Test
    void recordsARunCutShortOrFailed() {
        when(baselines.isAwaiting(EXECUTION_ID)).thenReturn(true);

        listener.onEvent(event("TIMEOUT"));
        listener.onEvent(event("INTERNAL_ERROR"));

        verify(baselines).recordCutShort(EXECUTION_ID);
        verify(baselines).recordSandboxFailure(EXECUTION_ID);
        verifyNoInteractions(processor);
    }

    @Test
    void recordsCutShortByCorrelationWhenExecutionIdWasNotPersistedYet() {
        String correlation = ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner.CORRELATION_PREFIX
                + UUID.randomUUID();
        when(baselines.recordOutcomeByCorrelation(eq(correlation), any())).thenReturn(true);

        listener.onEvent(event("TIMEOUT", correlation));

        verify(baselines).recordOutcomeByCorrelation(eq(correlation), any());
        verify(baselines, never()).recordCutShort(EXECUTION_ID);
        verifyNoInteractions(processor);
    }

    @Test
    void leavesARunTheSandboxDoesNotKnowPending() {
        when(baselines.isAwaiting(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenThrow(new SandboxResultNotFoundException("unknown", null));

        listener.onEvent(event("COMPLETED"));

        verify(baselines, never()).recordSandboxAnswer(anyString(), any());
    }

    @Test
    void leavesAnIncompleteRecoveredBaselinePending() {
        SandboxClientProperties properties = new SandboxClientProperties();
        properties.setResultSchema("v2");
        listener = new SandboxResultListener(kafkaProperties, properties, new SandboxResultAdapter(), client,
                processor, mock(ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler.class));
        listener.setBugFixBaselines(baselines);
        when(client.fetchNormalizedResult(EXECUTION_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder().schemaVersion(1).status("COMPLETED").compiled(true)
                        .suites(List.of(SandboxNormalizedResultPayload.SuitePayload.builder()
                                .id("suite-1").status("RUNNING").build()))
                        .tests(List.of(SandboxNormalizedResultPayload.TestPayload.builder()
                                .className("app.Test").methodName("testCase").state("PASSED").build()))
                        .build());

        listener.onRecoveryRequested(new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRecoveryRequested(
                UUID.randomUUID().toString(), EXECUTION_ID));

        verify(baselines, never()).recordSandboxAnswerByCorrelation(anyString(), any());
    }

    @Test
    void handsEveryOtherRunToTheCorrectionProcessor() {
        when(baselines.isAwaiting(EXECUTION_ID)).thenReturn(false);
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(SandboxFixtures.suiteRan(2, 0));

        listener.onEvent(event("COMPLETED"));

        verify(processor).process(any());
        verify(baselines, never()).recordSandboxAnswer(anyString(), any());
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String status) {
        return event(status, null);
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String status, String attemptId) {
        return new EventEnvelope<>(UUID.randomUUID(), kafkaProperties.getResultEventType(), 1, Instant.now(),
                "tema-06-sandbox", SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID)
                        .status(status).attemptId(attemptId).build());
    }
}
