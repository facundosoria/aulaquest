package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The re-correction hook of the result listener: a notice that belongs to a re-correction is handled
 * there and never reaches the correction processor; any other notice follows the ordinary path.
 */
class SandboxResultListenerRegradeRoutingTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();
    private final SandboxClientProperties clientProperties = new SandboxClientProperties();
    private final SandboxResultClient client = mock(SandboxResultClient.class);
    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);
    private final RegradeResultHandler regradeResults = mock(RegradeResultHandler.class);
    private final SandboxResultListener listener = new SandboxResultListener(kafkaProperties, clientProperties,
            new SandboxResultAdapter(), client, processor, regradeResults);

    @Test
    void aNoticeOfARegradeGoesToTheHandlerAndNeverToTheCorrectionProcessor() {
        when(regradeResults.handleIfRegrade(any())).thenReturn(true);

        listener.onEvent(event("COMPLETED"));

        verify(regradeResults).handleIfRegrade(any());
        verifyNoInteractions(processor);
        verify(client, never()).fetchGradingJobResult(anyString());
    }

    @Test
    void aFastRegradeNoticeIsClaimedByItsCorrelationBeforeTheOrdinaryPath() {
        String regradeId = "11111111-1111-1111-1111-111111111111";
        when(regradeResults.handleIfRegrade(any())).thenReturn(true);

        listener.onEvent(event("COMPLETED", "regrade:" + regradeId));

        verify(regradeResults).handleIfRegrade(any());
        verify(processor, never()).hasPending(anyString());
        verify(processor, never()).process(any());
    }

    @Test
    void aNoticeThatIsNotARegradeFollowsTheOrdinaryPathUnchanged() {
        when(regradeResults.handleIfRegrade(any())).thenReturn(false);
        when(processor.hasPending(EXECUTION_ID)).thenReturn(false);

        listener.onEvent(event("COMPLETED"));

        verify(regradeResults).handleIfRegrade(any());
        verify(processor).hasPending(EXECUTION_ID);
        verify(processor, never()).process(any());
    }

    @Test
    void anEventOfAnotherTypeIsIgnoredBeforeAnyRegradeCheck() {
        listener.onEvent(new EventEnvelope<>(UUID.randomUUID(), "SOMETHING_ELSE", 1, Instant.now(), "other",
                SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status("COMPLETED").build()));

        verifyNoInteractions(regradeResults, processor);
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String status) {
        return event(status, null);
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String status, String attemptId) {
        return new EventEnvelope<>(UUID.randomUUID(), kafkaProperties.getResultEventType(), 1, Instant.now(),
                "tema-06-sandbox", SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status(status)
                        .attemptId(attemptId).build());
    }
}
