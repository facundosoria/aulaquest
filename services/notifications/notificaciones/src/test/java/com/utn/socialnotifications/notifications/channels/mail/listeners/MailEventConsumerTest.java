package com.utn.socialnotifications.notifications.channels.mail.listeners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.core.DeliveryOrigin;
import com.utn.socialnotifications.notifications.channels.mail.core.DispatchOutcome;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

class MailEventConsumerTest {

    private final ObjectMapper objectMapper = Jackson2ObjectMapperBuilder.json()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();
    private final MailDispatchService dispatchService = mock(MailDispatchService.class);
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final MailEventConsumer consumer =
            new MailEventConsumer(objectMapper, dispatchService, kafkaTemplate, new KafkaTopicsProperties());

    private final UUID eventId = UUID.randomUUID();
    private final EventEnvelope<MailRequestedPayload> envelope = new EventEnvelope<>(
            eventId, "EMAIL_2FA", 1, Instant.now(), "test-producer",
            new MailRequestedPayload("user@example.com", Map.of()));

    @BeforeEach
    void setUp() {
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    void inAppEventOnNotificationsTopicIsIgnored() throws Exception {
        EventEnvelope<MailRequestedPayload> inApp = new EventEnvelope<>(
                eventId, "ACADEMIC_DATA_EXPIRING", 1, Instant.now(), "test-producer",
                new MailRequestedPayload(null, Map.of()));
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        consumer.onMailEvent(record("notifications.events", objectMapper.writeValueAsString(inApp)), acknowledgment);

        verify(dispatchService, never()).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void emailOnNotificationsTopicIsDispatched() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        consumer.onMailEvent(record("notifications.events"), acknowledgment);

        verify(dispatchService).dispatch(any(EventEnvelope.class), eq(DeliveryOrigin.MAIN_TOPIC));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void snake_case_course_invitation_contract_is_dispatched() throws Exception {
        UUID message_id = UUID.fromString("6d70d204-d33d-47ea-9751-f12ab7f718a2");
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());
        String json = """
                {
                  "event_id": "6d70d204-d33d-47ea-9751-f12ab7f718a2",
                  "event_type": "EMAIL_COURSE_INVITATION_NEW",
                  "event_version": 1,
                  "timestamp": "2026-10-04T12:00:00Z",
                  "producer": "tema-01-users-service",
                  "payload": {
                    "to": "student@example.com",
                    "correlation_id": "roster-9",
                    "variables": {
                      "materia": "Programacion IV",
                      "enlace": "https://app.example/invitation#token=abc",
                      "vence_en_horas": 72
                    }
                  }
                }
                """;

        consumer.onMailEvent(record("notifications.events", json), mock(Acknowledgment.class));

        ArgumentCaptor<EventEnvelope<MailRequestedPayload>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(dispatchService).dispatch(captor.capture(), eq(DeliveryOrigin.MAIN_TOPIC));
        assertEquals(message_id, captor.getValue().eventId());
        assertEquals("EMAIL_COURSE_INVITATION_NEW", captor.getValue().eventType());
        assertEquals("student@example.com", captor.getValue().payload().to());
        assertEquals("roster-9", captor.getValue().payload().correlationId());
        assertEquals("Programacion IV", captor.getValue().payload().variables().get("materia"));
    }

    @Test
    void snake_case_course_invitation_still_dispatches() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());

        consumer.onMailEvent(record("notifications.events"), mock(Acknowledgment.class));

        ArgumentCaptor<EventEnvelope<MailRequestedPayload>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(dispatchService).dispatch(captor.capture(), eq(DeliveryOrigin.MAIN_TOPIC));
        assertEquals(eventId, captor.getValue().eventId());
        assertEquals("EMAIL_2FA", captor.getValue().eventType());
    }

    @Test
    void sentOutcomeAcksWithoutPublishing() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        consumer.onMailEvent(record("notifications.events"), acknowledgment);

        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void retryableShortRoutesToShortLane() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.retryable(FailureReason.TRANSPORT_TRANSIENT, RetryPolicyClass.SHORT, "down"));
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        consumer.onMailEvent(record("notifications.events"), acknowledgment);

        verify(kafkaTemplate).send(eq("mail.events.retry.short"), eq(eventId.toString()), anyString());
        verify(dispatchService).confirmRetryHandoff(eventId, FailureReason.TRANSPORT_TRANSIENT, "down");
        verify(acknowledgment).acknowledge();
    }

    @Test
    void retryableStandardRoutesToStandardLane() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.retryable(FailureReason.TRANSPORT_TRANSIENT, RetryPolicyClass.STANDARD, "down"));

        consumer.onMailEvent(record("notifications.events"), mock(Acknowledgment.class));

        verify(kafkaTemplate).send(eq("mail.events.retry.standard"), eq(eventId.toString()), anyString());
    }

    @Test
    void retryableQuotaRoutesToQuotaLane() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.retryable(FailureReason.PRODUCER_QUOTA, RetryPolicyClass.QUOTA, "quota"));

        consumer.onMailEvent(record("notifications.events"), mock(Acknowledgment.class));

        verify(kafkaTemplate).send(eq("mail.events.retry.quota"), eq(eventId.toString()), anyString());
    }

    @Test
    void terminalOutcomeRoutesToDlt() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.terminal(FailureReason.UNKNOWN_TEMPLATE, "unknown"));

        consumer.onMailEvent(record("notifications.events"), mock(Acknowledgment.class));

        verify(kafkaTemplate).send(eq("mail.events.dlt"), eq(eventId.toString()), anyString());
        verify(dispatchService, never()).confirmRetryHandoff(any(), any(), any());
    }

    @Test
    void malformedPayloadOnNotificationsTopicIsIgnored() throws Exception {
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        consumer.onMailEvent(record("notifications.events", "not-json"), acknowledgment);

        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
        verify(dispatchService, never()).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void envelopeWithoutEventIdRoutesToDlt() throws Exception {
        EventEnvelope<MailRequestedPayload> noId = new EventEnvelope<>(
                null, "EMAIL_2FA", 1, Instant.now(), "test-producer",
                new MailRequestedPayload("user@example.com", Map.of()));

        consumer.onMailEvent(record("notifications.events", objectMapper.writeValueAsString(noId)),
                mock(Acknowledgment.class));

        verify(kafkaTemplate).send(eq("mail.events.dlt"), eq(eventId.toString()), anyString());
    }

    @Test
    void populatesAndClearsEventMdc() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());
        RecordHeaders headers = new RecordHeaders();
        headers.add("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01".getBytes(StandardCharsets.UTF_8));

        consumer.onMailEvent(record("notifications.events", headers), mock(Acknowledgment.class));

        assertNull(MDC.get("traceId"));
        assertNull(MDC.get("eventId"));
    }

    @Test
    void recordWithoutTraceparentDoesNotFail() throws Exception {
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.sent());

        consumer.onMailEvent(record("notifications.events"), mock(Acknowledgment.class));

        verify(dispatchService).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
    }

    private ConsumerRecord<String, String> record(final String topic) throws Exception {
        return record(topic, new RecordHeaders());
    }

    private ConsumerRecord<String, String> record(final String topic, final String value) {
        return new ConsumerRecord<>(
                topic, 0, 0L, Instant.now().toEpochMilli(), TimestampType.CREATE_TIME, -1, -1,
                eventId.toString(), value, new RecordHeaders(), Optional.empty());
    }

    private ConsumerRecord<String, String> record(final String topic, final RecordHeaders headers) throws Exception {
        return new ConsumerRecord<>(
                topic, 0, 0L, Instant.now().toEpochMilli(), TimestampType.CREATE_TIME, -1, -1,
                eventId.toString(), objectMapper.writeValueAsString(envelope), headers, Optional.empty());
    }
}
