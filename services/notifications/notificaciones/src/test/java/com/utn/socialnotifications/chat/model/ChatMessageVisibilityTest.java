package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatMessageVisibilityTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");
    private static final UUID AUTHOR = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID OTHER = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @Test
    void anAllowedMessageIsVisibleToTheRoomWithItsOriginalText() {
        ChatMessage message = message(ModerationStatus.ALLOWED, NOW);

        assertFalse(message.isHiddenFromRoom());
        assertTrue(message.isVisibleTo(OTHER));
        assertEquals("hola", message.visibleContent());
    }

    @Test
    void anUnpublishedPendingMessageIsOnlyVisibleToTheAuthor() {
        ChatMessage message = message(ModerationStatus.PENDING, null);

        assertTrue(message.isHiddenFromRoom());
        assertTrue(message.isVisibleTo(AUTHOR));
        assertFalse(message.isVisibleTo(OTHER));
        assertEquals("hola", message.visibleContent());
    }

    @Test
    void aReportedPendingMessageStaysInTheRoomAsInReview() {
        ChatMessage message = message(ModerationStatus.PENDING, NOW);

        assertFalse(message.isHiddenFromRoom());
        assertTrue(message.isVisibleTo(OTHER));
        assertEquals(ModerationCopy.IN_REVIEW, message.visibleContent());
    }

    @Test
    void aPublishedBlockBecomesATombstone() {
        ChatMessage message = message(ModerationStatus.BLOCKED, NOW);

        assertFalse(message.isHiddenFromRoom());
        assertTrue(message.isVisibleTo(OTHER));
        assertEquals(ModerationCopy.DELETED, message.visibleContent());
    }

    @Test
    void anUnpublishedBlockIsVisibleToNobody() {
        ChatMessage message = message(ModerationStatus.BLOCKED, null);

        assertTrue(message.isHiddenFromRoom());
        assertFalse(message.isVisibleTo(AUTHOR));
        assertFalse(message.isVisibleTo(OTHER));
    }

    private static ChatMessage message(final ModerationStatus status, final Instant publishedAt) {
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(UUID.randomUUID())
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("hola")
                .moderationStatus(status)
                .createdAt(NOW);
        if (publishedAt != null) {
            builder.publishedAt(publishedAt);
        }
        return builder.build();
    }
}
