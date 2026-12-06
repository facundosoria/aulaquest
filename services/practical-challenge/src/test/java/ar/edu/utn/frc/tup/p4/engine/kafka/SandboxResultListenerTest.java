package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What the listener does with each status of the notice, with the claim check
 * and the processor mocked.
 */
class SandboxResultListenerTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();

    private final SandboxClientProperties clientProperties = legacyV1Properties();

    private final SandboxResultClient client = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private final SandboxResultListener listener =
            new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor,
                    mock(RegradeResultHandler.class));

    private static SandboxClientProperties legacyV1Properties() {
        SandboxClientProperties legacy = new SandboxClientProperties();
        legacy.setResultSchema("v1");
        return legacy;
    }

    @Test
    void theDefaultEventTypeIsTheOneOfTheSandbox() {
        assertEquals("EXECUTION_COMPLETED", kafkaProperties.getResultEventType());
    }

    @Test
    void aCompletedRunFetchesItsResultAndCompletesTheCorrection() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(
                SandboxFixtures.suiteRan(2, 0));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED"));

        ArgumentCaptor<SandboxResult> completed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(completed.capture());
        assertEquals(EXECUTION_ID, completed.getValue().getSandboxExecutionId());
        assertEquals(2, completed.getValue().getRunnerResult().passedCount());
    }

    @Test
    void aCompletedRunTheSandboxDoesNotKnowIsLeftPartialWithoutFailingSoItIsNotParked() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenThrow(new SandboxResultNotFoundException("unknown", null));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED"));

        verify(processor, never()).process(any());
    }

    @Test
    void aCompletedRunWhoseResultCannotBeReadStillFailsSoItIsRetriedThenParked() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenThrow(new SandboxResultUnavailableException("gateway down"));

        assertThrows(SandboxResultUnavailableException.class,
                () -> listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED")));
        verify(processor, never()).process(any());
    }

    @Test
    void aCompletedRunWithoutAPartialCorrectionIsNotFetched() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(false);

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED"));

        verify(client, never()).fetchResult(any());
        verify(processor, never()).process(any());
    }

    @Test
    void aCompletedRunWhoseResultCannotBeReadFailsSoTheErrorHandlerRetriesIt() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenThrow(new SandboxResultUnavailableException("down"));

        assertThrows(SandboxResultUnavailableException.class,
                () -> listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED")));
        verify(processor, never()).process(any());
    }

    @Test
    void aTimedOutOrMemoryLimitedRunIsGradedWithoutFetchingAnything() {
        listener.onEvent(event(kafkaProperties.getResultEventType(), "TIMEOUT"));
        listener.onEvent(event(kafkaProperties.getResultEventType(), "MEMORY_LIMIT"));

        ArgumentCaptor<SandboxResult> graded = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor, org.mockito.Mockito.times(2)).process(graded.capture());
        verify(client, never()).fetchResult(any());
        assertTrue(graded.getValue().getRunnerResult().getCases().get(0).isTimedOut());
        assertFalse(graded.getValue().getRunnerResult().hasCompilationError());
    }

    @Test
    void aFailureOfTheSandboxIsNotGradedAndIsClosedAtOnceAsAnEnvironmentFailure() {
        listener.onEvent(event(kafkaProperties.getResultEventType(), "INTERNAL_ERROR"));

        ArgumentCaptor<SandboxResult> closed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(closed.capture());
        assertFalse(closed.getValue().isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, closed.getValue().getUngradedReason());
        verify(client, never()).fetchResult(any());
    }

    @Test
    void anEventOfAnotherTypeIsIgnored() {
        listener.onEvent(event("EXECUTION_STARTED", "COMPLETED"));

        verify(processor, never()).process(any());
        verify(processor, never()).hasPending(any());
    }

    @Test
    void anEmptyRecordIsIgnored() {
        listener.onEvent(null);

        verify(processor, never()).process(any());
    }

    @Test
    void aNoticeThatCannotBeUnderstoodFailsSoTheErrorHandlerParksIt() {
        assertThrows(InvalidSandboxResultException.class,
                () -> listener.onEvent(event(kafkaProperties.getResultEventType(), "RUNNING")));
        verify(processor, never()).process(any());
    }

    @Test
    void completesABugFixBaselineByItsDurableCorrelationBeforeTheExecutionIdIsStored() {
        String correlation = BugFixBaselineRunner.CORRELATION_PREFIX + UUID.randomUUID();
        BugFixBaselineService baselines = mock(BugFixBaselineService.class);
        listener.setBugFixBaselines(baselines);
        when(baselines.recordSandboxAnswerByCorrelation(eq(correlation), any())).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID, correlation)).thenReturn(SandboxFixtures.suiteRan(2, 0));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED", correlation));

        verify(baselines).recordSandboxAnswerByCorrelation(eq(correlation), any());
        verify(baselines, never()).recordSandboxAnswerByCorrelation(isNull(), any());
        verify(baselines, never()).recordSandboxAnswer(any(), any());
    }

    @Test
    void completesABugFixPreviewByItsDurableCorrelationBeforeTheExecutionIdIsStored() {
        String correlation = BugFixPreviewRunner.CORRELATION_PREFIX + UUID.randomUUID();
        BugFixPreviewService previews = mock(BugFixPreviewService.class);
        listener.setBugFixPreviews(previews);
        when(previews.recordSandboxAnswerByCorrelation(eq(correlation), any())).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID, correlation)).thenReturn(SandboxFixtures.suiteRan(1, 0));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED", correlation));

        verify(previews).recordSandboxAnswerByCorrelation(eq(correlation), any());
        verify(previews, never()).recordAnswer(any(), any());
    }

    @Test
    void completesARefactoringBaselineByItsDurableCorrelationBeforeTheExecutionIdIsStored() {
        String correlation = RefactoringBaselineRunner.CORRELATION_PREFIX + UUID.randomUUID();
        RefactoringBaselineService baselines = mock(RefactoringBaselineService.class);
        listener.setRefactoringBaselines(baselines);
        when(baselines.recordSandboxAnswerByCorrelation(eq(correlation), eq(EXECUTION_ID), any())).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID, correlation)).thenReturn(SandboxFixtures.suiteRan(1, 0));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED", correlation));

        verify(baselines).recordSandboxAnswerByCorrelation(eq(correlation), eq(EXECUTION_ID), any());
        verify(baselines, never()).recordSandboxAnswer(any(), any());
    }

    @Test
    void completesARefactoringPreviewByItsDurableCorrelationBeforeTheExecutionIdIsStored() {
        String correlation = RefactoringPreviewRunner.CORRELATION_PREFIX + UUID.randomUUID();
        RefactoringPreviewService previews = mock(RefactoringPreviewService.class);
        listener.setRefactoringPreviews(previews);
        when(previews.recordSandboxAnswerByCorrelation(eq(correlation), eq(EXECUTION_ID), any())).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID, correlation)).thenReturn(SandboxFixtures.suiteRan(1, 0));

        listener.onEvent(event(kafkaProperties.getResultEventType(), "COMPLETED", correlation));

        verify(previews).recordSandboxAnswerByCorrelation(eq(correlation), eq(EXECUTION_ID), any());
        verify(previews, never()).recordAnswer(any(), any(RunnerResult.class));
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String type, String status) {
        return event(type, status, null);
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String type, String status, String attemptId) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, Instant.now(), "tema-06-sandbox",
                SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status(status)
                        .attemptId(attemptId).build());
    }
}
