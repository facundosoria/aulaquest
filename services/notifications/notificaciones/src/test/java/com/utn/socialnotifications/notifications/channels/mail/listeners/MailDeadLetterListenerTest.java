package com.utn.socialnotifications.notifications.channels.mail.listeners;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class MailDeadLetterListenerTest {

    private final UUID eventId = UUID.randomUUID();
    private final EventEnvelope<MailRequestedPayload> envelope = new EventEnvelope<>(
            eventId, "EMAIL_2FA", 1, Instant.now(), "test-producer",
            new MailRequestedPayload("user@example.com", Map.of()));

    private final ObjectMapper objectMapper = mock(ObjectMapper.class);
    private final MailDispatchService dispatchService = mock(MailDispatchService.class);
    private final MailDeadLetterListener listener = new MailDeadLetterListener(objectMapper, dispatchService);

    @Test
    void marksFailedWithReasonFromHeader() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        RecordHeaders headers = new RecordHeaders();
        headers.add("x-mail-failure-reason", "PRODUCER_QUOTA".getBytes(StandardCharsets.UTF_8));
        headers.add("x-mail-failure-error", "quota exceeded".getBytes(StandardCharsets.UTF_8));

        listener.onDlt(record(headers), mock(Acknowledgment.class));

        verify(dispatchService).markFailed(eventId, FailureReason.PRODUCER_QUOTA, "Sent to DLT: quota exceeded");
    }

    @Test
    void fallsBackToTransientWhenReasonHeaderIsMissing() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);

        listener.onDlt(record(new RecordHeaders()), mock(Acknowledgment.class));

        verify(dispatchService).markFailed(eventId, FailureReason.TRANSPORT_TRANSIENT, "Sent to DLT");
    }

    @Test
    void fallsBackToTransientWhenReasonHeaderIsNotAValidEnum() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        RecordHeaders headers = new RecordHeaders();
        headers.add("x-mail-failure-reason", "NOT_A_REASON".getBytes(StandardCharsets.UTF_8));

        listener.onDlt(record(headers), mock(Acknowledgment.class));

        verify(dispatchService).markFailed(eventId, FailureReason.TRANSPORT_TRANSIENT, "Sent to DLT");
    }

    @Test
    void aRecordWithoutAnEventIdIsAcknowledgedAndNotMarkedFailed() throws Exception {
        EventEnvelope<MailRequestedPayload> withoutId = new EventEnvelope<>(
                null, "EMAIL_2FA", 1, Instant.now(), "test-producer",
                new MailRequestedPayload("user@example.com", Map.of()));
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(withoutId);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onDlt(record(new RecordHeaders()), acknowledgment);

        verify(dispatchService, never()).markFailed(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aKnownReasonWithoutAnErrorHeaderUsesThePlainDltMessage() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        RecordHeaders headers = new RecordHeaders();
        headers.add("x-mail-failure-reason", "TRANSPORT_PERMANENT".getBytes(StandardCharsets.UTF_8));
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onDlt(record(headers), acknowledgment);

        verify(dispatchService).markFailed(eventId, FailureReason.TRANSPORT_PERMANENT, "Sent to DLT");
        verify(acknowledgment).acknowledge();
    }

    private ConsumerRecord<String, String> record(final Headers headers) {
        return new ConsumerRecord<>(
                "mail.events.dlt",
                0,
                0L,
                Instant.now().toEpochMilli(),
                TimestampType.CREATE_TIME,
                -1,
                -1,
                eventId.toString(),
                "{}",
                headers,
                Optional.empty());
    }
}