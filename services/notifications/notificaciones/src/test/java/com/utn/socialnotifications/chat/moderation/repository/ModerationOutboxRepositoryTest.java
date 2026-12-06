package com.utn.socialnotifications.chat.moderation.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration test suite for {@link ModerationOutboxRepository}.
 */
@SpringBootTest
@Transactional
@DisplayName("HU 4/2 / T01 - Moderation Outbox Repository Integration Suite")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ModerationOutboxRepositoryTest {

    @Autowired
    private ModerationOutboxRepository repository;

    @Test
    @DisplayName("Should save and query pending outbox events ordered by creation timestamp")
    void shouldSaveAndQueryPendingEvents() {
        UUID eventId = UUID.randomUUID();
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(eventId)
                .aggregateType("ChatMessage")
                .aggregateId(UUID.randomUUID().toString())
                .eventType("MODERATION_REQUESTED")
                .payload("{\"messageId\":\"" + eventId + "\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build();

        repository.saveAndFlush(event);

        List<ModerationOutboxEvent> pending = repository
                .findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING, PageRequest.of(0, 10));

        assertFalse(pending.isEmpty());
        ModerationOutboxEvent found = pending.stream()
                .filter(e -> e.getEventId().equals(eventId))
                .findFirst()
                .orElse(null);

        assertNotNull(found);
        assertEquals("ChatMessage", found.getAggregateType());
        assertEquals("MODERATION_REQUESTED", found.getEventType());
        assertEquals(OutboxStatus.PENDING, found.getStatus());
    }
}
