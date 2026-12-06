package ar.edu.utn.frc.tup.p4.services.messaging;

import ar.edu.utn.frc.tup.p4.repositories.ProcessedKafkaEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.UUID;

/** Executes a Kafka consumer effect once per event and logical consumer. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class KafkaInboxExecutor {

    /** Successful inbox claim result. */
    private static final int CLAIMED = 1;

    /** Kafka Inbox persistence. */
    private final ProcessedKafkaEventRepository processedEvents;

    /**
     * @param processedKafkaEvents Kafka Inbox persistence
     */
    public KafkaInboxExecutor(ProcessedKafkaEventRepository processedKafkaEvents) {
        this.processedEvents = processedKafkaEvents;
    }

    /**
     * Claims an event and invokes its effect exactly once after a successful
     * claim. A duplicate is intentionally acknowledged without invoking it.
     *
     * @param eventId event envelope id
     * @param consumerName stable name of the consumer
     * @param eventType accepted event type
     * @param effect database effect to apply
     */
    @Transactional
    public void execute(UUID eventId, String consumerName, String eventType, Runnable effect) {
        validate(eventId, consumerName, eventType, effect);
        if (processedEvents.claim(eventId, consumerName, eventType, Instant.now()) == CLAIMED) {
            effect.run();
        }
    }

    private void validate(UUID eventId, String consumerName, String eventType, Runnable effect) {
        if (eventId == null) {
            throw new IllegalArgumentException("Kafka event requires event_id");
        }
        if (!StringUtils.hasText(consumerName)) {
            throw new IllegalArgumentException("Kafka Inbox requires a consumer name");
        }
        if (!StringUtils.hasText(eventType)) {
            throw new IllegalArgumentException("Kafka event requires event_type");
        }
        if (effect == null) {
            throw new IllegalArgumentException("Kafka event effect is required");
        }
    }
}
