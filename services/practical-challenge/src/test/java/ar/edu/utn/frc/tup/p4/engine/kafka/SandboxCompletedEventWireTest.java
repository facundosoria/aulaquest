package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.Deserializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.kafka.support.serializer.SerializationUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The {@code EXECUTION_COMPLETED} event of the sandbox as it arrives from the broker, read by the
 * very deserializer the listener container uses. The sandbox publishes only snake_case keys
 * ({@code contratos-kafka} version 8, tpi-sandbox#273) and has no camelCase alias, and this
 * service reads one name per field.
 */
class SandboxCompletedEventWireTest {

    private static final String EXECUTION_ID = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d";

    private static final UUID OWNER = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final UUID FOREIGN = UUID.fromString("44444444-4444-4444-8444-444444444444");

    /** The complete payload as the sandbox documents it, optional fields included. */
    private static final String FULL_EVENT = """
            {
              "event_id": "7a3e813f-b88c-4cf2-9e8a-0d8591ef528c",
              "event_type": "EXECUTION_COMPLETED",
              "event_version": 1,
              "timestamp": "2026-10-11T18:30:00Z",
              "producer": "sandbox-service",
              "payload": {
                "execution_id": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
                "idempotency_key": "submission-123:1",
                "student_id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "course_id": "3207945e-0256-48ce-bf44-07b84d722d8a",
                "status": "COMPLETED",
                "profile_id": "java21-junit",
                "finished_at": "2026-10-11T18:30:00Z",
                "attempt_id": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
                "sha": "4f2a9c1e7b3d5a6f8e0c1b2d3a4f5e6d7c8b9a0f",
                "score": { "earned": 8.50, "max": 10.00 }
              }
            }
            """;

    /** An infrastructure failure: no attempt, no sha, no score, and the optional fields are absent. */
    private static final String MINIMAL_EVENT = """
            {
              "event_id": "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a11",
              "event_type": "EXECUTION_COMPLETED",
              "event_version": 1,
              "timestamp": "2026-10-11T18:31:00Z",
              "producer": "sandbox-service",
              "payload": {
                "execution_id": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
                "idempotency_key": "submission-123:1",
                "student_id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "course_id": "3207945e-0256-48ce-bf44-07b84d722d8a",
                "status": "INTERNAL_ERROR"
              }
            }
            """;

    /** The previous wire: the same event with camelCase names. */
    private static final String CAMEL_CASE_EVENT = """
            {
              "eventId": "7a3e813f-b88c-4cf2-9e8a-0d8591ef528c",
              "eventType": "EXECUTION_COMPLETED",
              "eventVersion": 1,
              "timestamp": "2026-10-11T18:30:00Z",
              "producer": "sandbox-service",
              "payload": { "executionId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d", "status": "COMPLETED" }
            }
            """;

    private final Deserializer<EventEnvelope<SandboxExecutionCompletedPayload>> deserializer =
            new SandboxKafkaConfiguration().sandboxResultConsumerFactory(new KafkaProperties())
                    .getValueDeserializer();

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();

    private final SandboxResultClient client = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private final SandboxResultListener listener = new SandboxResultListener(kafkaProperties, v1Properties(),
            new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

    @Test
    void theCompleteEventIsReadAndItsExtraFieldsAreIgnored() {
        EventEnvelope<SandboxExecutionCompletedPayload> event = read(FULL_EVENT);

        assertThat(event.eventType()).isEqualTo("EXECUTION_COMPLETED");
        assertThat(event.eventVersion()).isEqualTo(1);
        assertThat(event.timestamp()).isEqualTo(Instant.parse("2026-10-11T18:30:00Z"));
        assertThat(event.payload().getExecutionId()).isEqualTo(EXECUTION_ID);
        assertThat(event.payload().getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void anEventWithOnlyTheRequiredFieldsIsRead() {
        EventEnvelope<SandboxExecutionCompletedPayload> event = read(MINIMAL_EVENT);

        assertThat(event.payload().getExecutionId()).isEqualTo(EXECUTION_ID);
        assertThat(event.payload().getStatus()).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void aCompletedEventFetchesTheResultOfThatExecution() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(SandboxFixtures.suiteRan(2, 0));

        listener.onEvent(read(FULL_EVENT));

        verify(client).fetchResult(EXECUTION_ID);
        verify(processor).process(any());
    }

    @Test
    void aCamelCaseEventFailsToDeserializeSoTheContainerParksItInTheDeadLetterTopic() {
        RecordHeaders headers = new RecordHeaders();

        EventEnvelope<SandboxExecutionCompletedPayload> event = deserializer.deserialize("sandbox.events", headers,
                CAMEL_CASE_EVENT.getBytes(StandardCharsets.UTF_8));

        // The ErrorHandlingDeserializer hands over a null value plus the failure in a header; the error
        // handler of the container publishes the raw record to the dead letter topic. Nothing is processed.
        assertThat(event).isNull();
        assertThat(headers.lastHeader(SerializationUtils.VALUE_DESERIALIZER_EXCEPTION_HEADER)).isNotNull();
        verify(client, never()).fetchResult(any());
        verify(processor, never()).process(any());
    }

    @Test
    void aSnakeCaseEnvelopeWithCamelCasePayloadKeysIsRejectedWithoutProcessingAnything() {
        String mixed = FULL_EVENT.replace("\"execution_id\"", "\"executionId\"");

        // The envelope reads fine, the payload loses the execution id, and the listener refuses the notice
        // with the exception the container treats as not retryable (parked in the dead letter topic).
        EventEnvelope<SandboxExecutionCompletedPayload> event = read(mixed);

        assertThat(event.payload().getExecutionId()).isNull();
        assertThatThrownBy(() -> listener.onEvent(event)).isInstanceOf(InvalidSandboxResultException.class)
                .hasMessageContaining("execution id");
        verifyNothingWasProcessed();
    }

    @Test
    void aCamelCaseEnvelopeWithSnakeCasePayloadKeysFailsToDeserialize() {
        String mixed = FULL_EVENT.replace("\"event_type\"", "\"eventType\"")
                .replace("\"event_version\"", "\"eventVersion\"").replace("\"event_id\"", "\"eventId\"");
        RecordHeaders headers = new RecordHeaders();

        EventEnvelope<SandboxExecutionCompletedPayload> event = deserializer.deserialize("sandbox.events", headers,
                mixed.getBytes(StandardCharsets.UTF_8));

        assertThat(event).isNull();
        assertThat(headers.lastHeader(SerializationUtils.VALUE_DESERIALIZER_EXCEPTION_HEADER)).isNotNull();
    }

    @Test
    void anEventOfAnotherTypeIsIgnored() {
        listener.onEvent(read(FULL_EVENT.replace("EXECUTION_COMPLETED", "EXECUTION_STARTED")));

        verifyNothingWasProcessed();
    }

    @Test
    void theListenerDoesNotCheckTheEventVersionSoAnotherVersionIsProcessedLikeVersionOne() {
        // Pins the current behavior: event_version is read but never compared. If a stricter rule is wanted,
        // it is a decision of its own (it would park every event of a future version 2).
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(SandboxFixtures.suiteRan(1, 0));

        EventEnvelope<SandboxExecutionCompletedPayload> event = read(
                FULL_EVENT.replace("\"event_version\": 1", "\"event_version\": 2"));
        listener.onEvent(event);

        assertThat(event.eventVersion()).isEqualTo(2);
        verify(processor).process(any());
    }

    @Test
    void anEventStampedWithAnotherOrganizationThanTheRunOwnerIsRejectedBeforeAnyWork() {
        SandboxOrganizationResolver owners = mock(SandboxOrganizationResolver.class);
        when(owners.findExecutionOrganization(EXECUTION_ID)).thenReturn(Optional.of(OWNER));
        listener.setOrganizations(owners);
        EventEnvelope<SandboxExecutionCompletedPayload> foreign = read(FULL_EVENT.replace(
                "\"producer\": \"sandbox-service\",",
                "\"producer\": \"sandbox-service\", \"organization_id\": \"" + FOREIGN + "\","));

        assertThatThrownBy(() -> listener.onEvent(foreign)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("run owner");
        verifyNothingWasProcessed();
    }

    @Test
    void anEventWithTheOwnerOrganizationOrWithoutOneIsStillProcessed() {
        SandboxOrganizationResolver owners = mock(SandboxOrganizationResolver.class);
        when(owners.findExecutionOrganization(EXECUTION_ID)).thenReturn(Optional.of(OWNER));
        listener.setOrganizations(owners);
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchResult(EXECUTION_ID)).thenReturn(SandboxFixtures.suiteRan(2, 0));

        listener.onEvent(read(FULL_EVENT.replace("\"producer\": \"sandbox-service\",",
                "\"producer\": \"sandbox-service\", \"organization_id\": \"" + OWNER + "\",")));
        listener.onEvent(read(FULL_EVENT));

        verify(processor, times(2)).process(any());
    }

    @Test
    void anEventWithoutExecutionIdIsRejected() {
        EventEnvelope<SandboxExecutionCompletedPayload> event = read(
                FULL_EVENT.replace("\"execution_id\": \"9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d\",", ""));

        assertThatThrownBy(() -> listener.onEvent(event)).isInstanceOf(InvalidSandboxResultException.class);
        verifyNothingWasProcessed();
    }

    @Test
    void anEventWithAnUnknownStatusIsRejected() {
        EventEnvelope<SandboxExecutionCompletedPayload> event = read(
                FULL_EVENT.replace("\"status\": \"COMPLETED\"", "\"status\": \"EXPLODED\""));

        assertThatThrownBy(() -> listener.onEvent(event)).isInstanceOf(InvalidSandboxResultException.class)
                .hasMessageContaining("EXPLODED");
        verifyNothingWasProcessed();
    }

    private void verifyNothingWasProcessed() {
        verify(client, never()).fetchResult(any());
        verify(processor, never()).process(any());
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> read(String json) {
        EventEnvelope<SandboxExecutionCompletedPayload> event = deserializer.deserialize("sandbox.events",
                new RecordHeaders(), json.getBytes(StandardCharsets.UTF_8));
        assertThat(event).as("the event must deserialize").isNotNull();
        return event;
    }

    private static SandboxClientProperties v1Properties() {
        SandboxClientProperties legacy = new SandboxClientProperties();
        legacy.setResultSchema("v1");
        return legacy;
    }
}
