package com.utn.socialnotifications.chat.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * The retention rules only mean something against the real table: the row ages are timestamps the
 * database stores, and the delete has to reach them. It runs without the {@code kafka} profile on
 * purpose, which is the mode the job is made for.
 */
@SuppressWarnings("PMD.CommentSize")
@TestPropertySource(properties = "app.chat.outbox.retention-batch-size=2")
class ChatOutboxRetentionPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** The job under test, wired without the {@code kafka} profile. */
    @Autowired
    private ChatOutboxRetentionJob job;

    /** Outbox rows. */
    @Autowired
    private ChatOutboxEventRepository repository;

    /** Durable writer, which must keep storing rows while the relay is off. */
    @Autowired
    private ChatOutboxWriter writer;

    @BeforeEach
    void clearOutbox() {
        repository.deleteAll();
    }

    @Test
    void deletesOldPublishedAndFailedRowsAndKeepsTheRest() {
        final Instant now = Instant.now();
        final UUID oldPublished = published(now.minus(8, ChronoUnit.DAYS));
        final UUID recentPublished = published(now.minus(1, ChronoUnit.DAYS));
        final UUID oldFailed = failed(now.minus(40, ChronoUnit.DAYS));
        final UUID recentFailed = failed(now.minus(5, ChronoUnit.DAYS));
        final UUID oldPending = pending(now.minus(100, ChronoUnit.DAYS));

        job.purgeAndReportBacklog();

        assertThat(remainingIds())
                .doesNotContain(oldPublished, oldFailed)
                .containsExactlyInAnyOrder(recentPublished, recentFailed, oldPending);
    }

    @Test
    void deletesALargeBacklogInBoundedChunks() {
        final Instant now = Instant.now();
        for (int index = 0; index < 5; index++) {
            published(now.minus(10 + index, ChronoUnit.DAYS));
        }

        job.purgeAndReportBacklog();

        assertThat(remainingIds()).isEmpty();
    }

    @Test
    void theWriterKeepsRowsDurableWhenKafkaIsOff() {
        final UUID eventId = UUID.randomUUID();

        writer.enqueue(eventId, "CHAT_MESSAGE_SENT", "chat_message", UUID.randomUUID(),
                Map.of("status", "APPROVED"));

        assertThat(repository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventId()).isEqualTo(eventId);
            assertThat(event.getStatus()).isEqualTo(ChatOutboxStatus.PENDING);
        });
    }

    private List<UUID> remainingIds() {
        return repository.findAll().stream().map(ChatOutboxEvent::getEventId).collect(Collectors.toList());
    }

    private UUID published(final Instant when) {
        final UUID eventId = UUID.randomUUID();
        final ChatOutboxEvent event = new ChatOutboxEvent(eventId, "CHAT_MESSAGE_SENT", "chat_message",
                UUID.randomUUID(), "chat.events", "{}", when);
        event.markPublished(when);
        repository.saveAndFlush(event);
        return eventId;
    }

    private UUID failed(final Instant since) {
        final UUID eventId = UUID.randomUUID();
        final ChatOutboxEvent event = new ChatOutboxEvent(eventId, "CHAT_MESSAGE_SENT", "chat_message",
                UUID.randomUUID(), "chat.events", "{}", since);
        event.recordFailure("broker down", since.plusSeconds(1), true);
        repository.saveAndFlush(event);
        return eventId;
    }

    private UUID pending(final Instant since) {
        final UUID eventId = UUID.randomUUID();
        repository.saveAndFlush(new ChatOutboxEvent(eventId, "CHAT_MESSAGE_SENT", "chat_message",
                UUID.randomUUID(), "chat.events", "{}", since));
        return eventId;
    }
}
