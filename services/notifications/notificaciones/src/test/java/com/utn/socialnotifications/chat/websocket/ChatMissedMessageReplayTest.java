package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatLiveMessage;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Limit;

class ChatMissedMessageReplayTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID OTHER_CHANNEL_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID CURSOR_ID = UUID.randomUUID();
    private static final String SESSION_ID = "session-7";
    private static final Instant CURSOR_AT = Instant.parse("2026-10-04T12:00:00Z");

    private ChatMessageRepository messages;
    private ChatDelivery delivery;
    private ChatMissedMessageReplay replay;

    @BeforeEach
    void setUp() {
        messages = mock(ChatMessageRepository.class);
        delivery = mock(ChatDelivery.class);
        replay = new ChatMissedMessageReplay(messages, delivery, null, null);
    }

    @Test
    void sendsWhatWasPublishedAfterTheCursorToThatSessionAlone() {
        givenCursorInTheChannel();
        when(messages.findMissedSince(eq(CHANNEL_ID), eq(USER_ID), eq(CURSOR_AT), any(Limit.class)))
                .thenReturn(List.of(missed("uno"), missed("dos"), missed("tres")));

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        ArgumentCaptor<ChatLiveMessage> payloads = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery, times(3)).sendToSession(eq(SESSION_ID), payloads.capture());
        assertEquals("uno", payloads.getAllValues().get(0).body());
        assertEquals("tres", payloads.getAllValues().get(2).body());
    }

    @Test
    void aReplayedReplyCarriesWhoItAnswers() {
        givenCursorInTheChannel();
        final UUID parentId = UUID.randomUUID();
        when(messages.findById(parentId)).thenReturn(Optional.of(
                ChatFixtures.message(parentId, CHANNEL_ID, USER_ID, "prueba", false, CURSOR_AT)));
        when(messages.findMissedSince(eq(CHANNEL_ID), eq(USER_ID), eq(CURSOR_AT), any(Limit.class)))
                .thenReturn(List.of(ChatMessage.builder().id(UUID.randomUUID()).channelId(CHANNEL_ID)
                        .author(USER_ID, AuthorRole.STUDENT).content("probando")
                        .replyTo(parentId, ReplyType.QUOTE).moderationStatus(ModerationStatus.ALLOWED)
                        .createdAt(CURSOR_AT.plusSeconds(1)).build()));

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        ArgumentCaptor<ChatLiveMessage> payload = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).sendToSession(eq(SESSION_ID), payload.capture());
        assertEquals(new ReplyReference(parentId, "QUOTE", USER_ID, "prueba", true), payload.getValue().replyTo());
    }

    @Test
    void aReplayedBroadcastKeepsItsMark() {
        givenCursorInTheChannel();
        when(messages.findMissedSince(eq(CHANNEL_ID), eq(USER_ID), eq(CURSOR_AT), any(Limit.class)))
                .thenReturn(List.of(ChatMessage.builder().id(UUID.randomUUID()).channelId(CHANNEL_ID)
                        .author(USER_ID, AuthorRole.PROFESSOR).content("aviso")
                        .broadcastId(UUID.randomUUID()).moderationStatus(ModerationStatus.ALLOWED)
                        .createdAt(CURSOR_AT.plusSeconds(1)).build()));

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        ArgumentCaptor<ChatLiveMessage> payload = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).sendToSession(eq(SESSION_ID), payload.capture());
        assertEquals(true, payload.getValue().broadcast());
    }

    @Test
    void doesNotReplayAMessageModerationKeptOutOfTheRoom() {
        givenCursorInTheChannel();
        when(messages.findMissedSince(eq(CHANNEL_ID), eq(USER_ID), eq(CURSOR_AT), any(Limit.class)))
                .thenReturn(List.of(ChatFixtures.message(UUID.randomUUID(), CHANNEL_ID, USER_ID,
                        "insulto", true, CURSOR_AT.plusSeconds(1))));

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        verify(delivery, never()).sendToSession(anyString(), any(ChatLiveMessage.class));
    }

    @Test
    void aSubscriptionWithoutACursorIsNotCaughtUp() {
        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, null);

        verify(messages, never()).findById(any(UUID.class));
        verify(delivery, never()).sendToSession(anyString(), any(ChatLiveMessage.class));
    }

    @Test
    void refusesACursorThatIsNotAMessageOfThisChannel() {
        when(messages.findById(CURSOR_ID)).thenReturn(Optional.of(
                ChatFixtures.message(CURSOR_ID, OTHER_CHANNEL_ID, USER_ID, "ajeno", false, CURSOR_AT)));

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        verify(messages, never()).findMissedSince(any(UUID.class), any(UUID.class), any(Instant.class),
                any(Limit.class));
    }

    @Test
    void refusesACursorThatIsNotAnIdentifier() {
        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, "../../everything");

        verify(messages, never()).findById(any(UUID.class));
    }

    @Test
    void refusesACursorNobodyRecognises() {
        when(messages.findById(CURSOR_ID)).thenReturn(Optional.empty());

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        verify(messages, never()).findMissedSince(any(UUID.class), any(UUID.class), any(Instant.class),
                any(Limit.class));
    }

    @Test
    void readsAtMostOnePageWorthOfMissedMessages() {
        givenCursorInTheChannel();

        replay.replay(CHANNEL_ID, USER_ID, SESSION_ID, CURSOR_ID.toString());

        ArgumentCaptor<Limit> limit = ArgumentCaptor.forClass(Limit.class);
        verify(messages).findMissedSince(eq(CHANNEL_ID), eq(USER_ID), eq(CURSOR_AT), limit.capture());
        assertEquals(50, limit.getValue().max());
    }

    private void givenCursorInTheChannel() {
        when(messages.findById(CURSOR_ID)).thenReturn(Optional.of(
                ChatFixtures.message(CURSOR_ID, CHANNEL_ID, USER_ID, "lo ultimo que vi", false, CURSOR_AT)));
    }

    private ChatMessage missed(final String body) {
        return ChatFixtures.message(UUID.randomUUID(), CHANNEL_ID, UUID.randomUUID(), body, false,
                CURSOR_AT.plusSeconds(1));
    }
}
