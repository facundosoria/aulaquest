package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LiveMessageFanoutTest {

    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID MESSAGE = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-04T12:00:00Z");

    private ChatFanout live;
    private LiveMessageFanout fanout;

    @BeforeEach
    void setUp() {
        live = mock(ChatFanout.class);
        fanout = new LiveMessageFanout(live);
    }

    @Test
    void aDeliveredMessageIsAnnouncedWithTheFactsOfTheStoredRow() {
        fanout.delivered(message(ModerationStatus.ALLOWED));

        ArgumentCaptor<ChatMessageStored> announced = ArgumentCaptor.forClass(ChatMessageStored.class);
        verify(live).onMessageStored(announced.capture());
        assertEquals(CHANNEL, announced.getValue().channelId());
        assertEquals(MESSAGE, announced.getValue().messageId());
        assertEquals(AUTHOR, announced.getValue().authorId());
        assertEquals("hello", announced.getValue().body());
        assertEquals(NOW, announced.getValue().createdAt());
    }

    @Test
    void aReplyIsAnnouncedWithWhatItAnswers() {
        final UUID parent = UUID.randomUUID();

        fanout.delivered(ChatMessage.builder().id(MESSAGE).channelId(CHANNEL).author(AUTHOR, AuthorRole.STUDENT)
                .content("hello").replyTo(parent, com.utn.socialnotifications.chat.model.ReplyType.QUOTE)
                .moderationStatus(ModerationStatus.ALLOWED).createdAt(NOW).build());

        ArgumentCaptor<ChatMessageStored> announced = ArgumentCaptor.forClass(ChatMessageStored.class);
        verify(live).onMessageStored(announced.capture());
        assertEquals(parent, announced.getValue().parentMessageId());
        assertEquals("QUOTE", announced.getValue().replyType());
    }

    @Test
    void aBlockedMessageIsNeverAnnounced() {
        fanout.blocked(message(ModerationStatus.BLOCKED));

        verifyNoInteractions(live);
    }

    private static ChatMessage message(final ModerationStatus status) {
        return ChatMessage.builder()
                .id(MESSAGE)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("hello")
                .moderationStatus(status)
                .createdAt(NOW)
                .build();
    }
}
