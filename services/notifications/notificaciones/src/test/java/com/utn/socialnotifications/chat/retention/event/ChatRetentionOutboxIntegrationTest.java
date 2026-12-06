package com.utn.socialnotifications.chat.retention.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * The retention events must survive a broker that is down: they are stored in the chat outbox table in the
 * caller's transaction, and no Kafka template is involved (the test profile has none).
 */
@SpringBootTest
@Transactional
@DisplayName("Chat retention events are stored in the outbox without Kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class ChatRetentionOutboxIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

    @Autowired
    private ChatRetentionEventProducer producer;

    @Autowired
    private ChatOutboxEventRepository outbox;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("Started, expiring and expired events become PENDING rows for chat.events keyed by channel")
    void retentionEventsBecomePendingOutboxRows() throws Exception {
        final UUID channelId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();

        producer.publishRetentionStarted(new ChatRetentionStartedPayload(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                NOW, NOW, NOW.plusSeconds(60), RetentionStatus.VIGENTE, "P5Y", null, null));
        producer.publishRetentionExpiring(new ChatRetentionExpiringPayload(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                NOW, NOW.plusSeconds(60), RetentionStatus.VIGENTE, "P5Y", NOW));
        producer.publishRetentionExpired(new ChatRetentionExpiredPayload(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                NOW, NOW.plusSeconds(60), RetentionStatus.PENDIENTE_DE_DECISION, "P5Y", NOW));
        outbox.flush();

        final List<ChatOutboxEvent> rows = outbox.findAll().stream()
                .filter(row -> channelId.equals(row.getAggregateId()))
                .toList();
        assertThat(rows).hasSize(3)
                .extracting(ChatOutboxEvent::getEventType)
                .containsExactlyInAnyOrder("CHAT_RETENTION_STARTED", "CHAT_RETENTION_EXPIRING", "CHAT_RETENTION_EXPIRED");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getStatus()).isEqualTo(ChatOutboxStatus.PENDING);
            assertThat(row.getDestinationTopic()).isEqualTo("chat.events");
            final JsonNode envelope = objectMapper.readTree(row.getPayload());
            assertThat(envelope.path("producer").asText()).isEqualTo("tema-11-chat");
            assertThat(envelope.path("payload").path("channel_id").asText()).isEqualTo(channelId.toString());
        });
    }
}
