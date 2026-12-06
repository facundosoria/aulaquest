package com.utn.socialnotifications.chat.retention.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests verifying {@link ChatRetentionEventProducer} (HU 5/2 - T03, T05, BR-01, BR-02).
 *
 * <p>The producer never touches Kafka: it stores the canonical envelope in the chat outbox, keyed by channel.</p>
 */
@DisplayName("HU 5/2 / T03 — Chat retention event producer")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class ChatRetentionEventProducerTest {

    private static final String AGGREGATE_TYPE = "chat_channel_retention";
    private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

    private ChatOutboxWriter outboxWriter;
    private ChatRetentionEventProducer producer;
    private final UUID channelId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        outboxWriter = mock(ChatOutboxWriter.class);
        producer = new ChatRetentionEventProducer(outboxWriter);
    }

    @Test
    @DisplayName("Stores the started event in the outbox, keyed by channel, with the canonical envelope")
    void storesTheStartedEventInTheOutbox() {
        final ChatRetentionStartedPayload payload = new ChatRetentionStartedPayload(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                NOW, NOW, NOW.plusSeconds(86400L * 365 * 5),
                RetentionStatus.VIGENTE, "P5Y", null, null);

        producer.publishRetentionStarted(payload);

        final EventEnvelope<?> envelope = captureEnvelope(ChatRetentionEventProducer.EVENT_TYPE);
        assertThat(envelope.eventType()).isEqualTo("CHAT_RETENTION_STARTED");
        assertThat(envelope.producer()).isEqualTo("tema-11-chat");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.payload()).isSameAs(payload);
    }

    @Test
    @DisplayName("Stores the expiring pre-warning in the outbox, keyed by channel")
    void storesTheExpiringEventInTheOutbox() {
        final ChatRetentionExpiringPayload payload = new ChatRetentionExpiringPayload(
                channelId, courseId, ChannelRetentionType.TEACHER_TEACHER,
                NOW, NOW.plusSeconds(60), RetentionStatus.VIGENTE, "P5Y", NOW);

        producer.publishRetentionExpiring(payload);

        final EventEnvelope<?> envelope = captureEnvelope(ChatRetentionEventProducer.EVENT_TYPE_EXPIRING);
        assertThat(envelope.eventType()).isEqualTo("CHAT_RETENTION_EXPIRING");
        assertThat(envelope.payload()).isSameAs(payload);
    }

    @Test
    @DisplayName("Stores the expired event in the outbox, keyed by channel")
    void storesTheExpiredEventInTheOutbox() {
        final ChatRetentionExpiredPayload payload = new ChatRetentionExpiredPayload(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                NOW, NOW.plusSeconds(60), RetentionStatus.PENDIENTE_DE_DECISION, "P5Y", NOW);

        producer.publishRetentionExpired(payload);

        final EventEnvelope<?> envelope = captureEnvelope(ChatRetentionEventProducer.EVENT_TYPE_EXPIRED);
        assertThat(envelope.eventType()).isEqualTo("CHAT_RETENTION_EXPIRED");
        assertThat(envelope.payload()).isSameAs(payload);
    }

    @Test
    @DisplayName("Skips a null payload without touching the outbox")
    void skipsNullPayloads() {
        producer.publishRetentionStarted(null);
        producer.publishRetentionExpiring(null);
        producer.publishRetentionExpired(null);

        verify(outboxWriter, never()).enqueue(any(), anyString(), anyString(), any(), any());
    }

    private EventEnvelope<?> captureEnvelope(final String eventType) {
        final ArgumentCaptor<UUID> eventId = ArgumentCaptor.forClass(UUID.class);
        final ArgumentCaptor<Object> envelope = ArgumentCaptor.forClass(Object.class);
        verify(outboxWriter).enqueue(eventId.capture(), eq(eventType), eq(AGGREGATE_TYPE), eq(channelId),
                envelope.capture());
        assertThat(envelope.getValue()).isInstanceOf(EventEnvelope.class);
        final EventEnvelope<?> captured = (EventEnvelope<?>) envelope.getValue();
        assertThat(captured.eventId()).isEqualTo(eventId.getValue());
        return captured;
    }
}
