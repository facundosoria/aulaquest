package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What the listener does in v2 schema mode: it fetches the normalized result,
 * parses it with the v2 adapter, and completes the correction.
 */
class SandboxResultListenerV2Test {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();

    private final SandboxClientProperties clientProperties = new SandboxClientProperties();

    private final SandboxResultClient client = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private SandboxResultListener listener;

    @Test
    void aCompletedRunInV2SchemaFetchesNormalizedResultAndCompletesTheCorrection() {
        clientProperties.setResultSchema("v2");
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchNormalizedResult(EXECUTION_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder()
                        .schemaVersion(1)
                        .status("COMPLETED")
                        .compiled(true)
                        .tests(List.of(
                                SandboxNormalizedResultPayload.TestPayload.builder()
                                        .className("app.Test")
                                        .methodName("testCase")
                                        .state("PASSED")
                                        .build()))
                        .build());

        listener.onEvent(event("EXECUTION_COMPLETED", "COMPLETED"));

        ArgumentCaptor<SandboxResult> completed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(completed.capture());
        assertEquals(EXECUTION_ID, completed.getValue().getSandboxExecutionId());
        assertEquals(1, completed.getValue().getRunnerResult().passedCount());
        assertEquals(1, completed.getValue().getTestsTotal());
        verify(client, never()).fetchResult(any());
    }

    @Test
    void aCompletedRunInV2SchemaTheSandboxDoesNotKnowIsLeftPartial() {
        clientProperties.setResultSchema("v2");
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchNormalizedResult(EXECUTION_ID))
                .thenThrow(new SandboxResultNotFoundException("unknown", null));

        listener.onEvent(event("EXECUTION_COMPLETED", "COMPLETED"));

        verify(processor, never()).process(any());
        verify(client, never()).fetchResult(any());
    }

    @Test
    void aCompletedRunInV2SchemaWhoseResultCannotBeReadStillFails() {
        clientProperties.setResultSchema("v2");
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchNormalizedResult(EXECUTION_ID))
                .thenThrow(new SandboxResultUnavailableException("gateway down"));

        assertThrows(SandboxResultUnavailableException.class,
                () -> listener.onEvent(event("EXECUTION_COMPLETED", "COMPLETED")));
        verify(processor, never()).process(any());
    }

    @Test
    void aFailureOfTheSandboxIsNotGradedInV2() {
        clientProperties.setResultSchema("v2");
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        listener.onEvent(event("EXECUTION_COMPLETED", "INTERNAL_ERROR"));

        ArgumentCaptor<SandboxResult> closed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(closed.capture());
        assertFalse(closed.getValue().isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, closed.getValue().getUngradedReason());
        verify(client, never()).fetchNormalizedResult(any());
        verify(client, never()).fetchResult(any());
    }

    @Test
    void inV1SchemaTheOldPathIsUsed() {
        clientProperties.setResultSchema("v1");
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(
                SandboxExecutionResultPayload.builder()
                        .status("COMPLETED")
                        .result(SandboxExecutionResultPayload.ResultPayload.builder()
                                .exitCode(0)
                                .build())
                        .build());

        listener.onEvent(event("EXECUTION_COMPLETED", "COMPLETED"));

        verify(processor).process(any());
        verify(client, never()).fetchNormalizedResult(any());
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String type, String status) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, Instant.now(), "tema-06-sandbox",
                SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status(status).build());
    }
}
