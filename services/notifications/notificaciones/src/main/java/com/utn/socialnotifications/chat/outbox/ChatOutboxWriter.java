package com.utn.socialnotifications.chat.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Stores chat events for asynchronous publication. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatOutboxWriter {

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Outbox table. */
    private final ChatOutboxEventRepository repository;

    /** Destination topic for chat events. */
    private final String topic;

    /**
     * Creates the writer.
     *
     * @param mapper JSON mapper.
     * @param outboxRepository outbox repository.
     * @param chatEventsTopic destination topic.
     */
    public ChatOutboxWriter(final ObjectMapper mapper,
                            final ChatOutboxEventRepository outboxRepository,
                            @Value("${app.kafka.topics.chat-events:chat.events}") final String chatEventsTopic) {
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.topic = Objects.requireNonNull(chatEventsTopic, "chatEventsTopic must not be null");
    }

    /**
     * Enqueues a serialized chat event.
     *
     * @param eventId event id.
     * @param eventType event type.
     * @param aggregateType aggregate type.
     * @param aggregateId Kafka key source.
     * @param envelope event envelope.
     */
    public void enqueue(final UUID eventId,
                        final String eventType,
                        final String aggregateType,
                        final UUID aggregateId,
                        final Object envelope) {
        try {
            repository.save(new ChatOutboxEvent(
                    eventId,
                    eventType,
                    aggregateType,
                    aggregateId,
                    topic,
                    objectMapper.writeValueAsString(envelope),
                    Instant.now()
            ));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize chat event", ex);
        }
    }
}
