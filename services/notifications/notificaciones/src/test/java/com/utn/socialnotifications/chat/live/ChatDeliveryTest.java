package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class ChatDeliveryTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final String SESSION_ID = "session-7";

    private SimpMessagingTemplate messaging;
    private ChatChannelMemberRepository members;
    private SimpleMeterRegistry meters;
    private ChatDelivery delivery;

    @BeforeEach
    void setUp() {
        messaging = mock(SimpMessagingTemplate.class);
        members = mock(ChatChannelMemberRepository.class);
        meters = new SimpleMeterRegistry();
        delivery = new ChatDelivery(messaging, meters, members, null);
    }

    @Test
    void announcesTheActivityToEveryMemberButTheAuthor() {
        final UUID author = UUID.randomUUID();
        final UUID bruno = UUID.randomUUID();
        final UUID sofia = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final Instant createdAt = Instant.now();
        when(members.findByChannelIdAndLeftAtIsNull(CHANNEL_ID)).thenReturn(List.of(
                ChatFixtures.member(CHANNEL_ID, author), ChatFixtures.member(CHANNEL_ID, bruno),
                ChatFixtures.member(CHANNEL_ID, sofia)));

        delivery.announceActivity(CHANNEL_ID, messageId, author, createdAt);

        final ChatActivityEvent event = new ChatActivityEvent(CHANNEL_ID, messageId, author, createdAt);
        verify(messaging).convertAndSendToUser(bruno.toString(), "/queue/chat-activity", event);
        verify(messaging).convertAndSendToUser(sofia.toString(), "/queue/chat-activity", event);
        verify(messaging, never()).convertAndSendToUser(eq(author.toString()), anyString(), any(Object.class));
    }

    @Test
    void announcesNothingWhenTheChannelHasNoOtherMember() {
        final UUID author = UUID.randomUUID();
        when(members.findByChannelIdAndLeftAtIsNull(CHANNEL_ID)).thenReturn(List.of(
                ChatFixtures.member(CHANNEL_ID, author)));

        delivery.announceActivity(CHANNEL_ID, UUID.randomUUID(), author, Instant.now());

        verifyNoInteractions(messaging);
    }

    @Test
    void aMemberListThatCannotBeReadNeverFailsTheSender() {
        when(members.findByChannelIdAndLeftAtIsNull(CHANNEL_ID)).thenThrow(new DataAccessResourceFailureException("db"));

        assertDoesNotThrow(() -> delivery.announceActivity(CHANNEL_ID, UUID.randomUUID(), UUID.randomUUID(),
                Instant.now()));
        verifyNoInteractions(messaging);
        assertEquals(1.0, meters.counter("chat.delivery.failed").count());
    }

    @Test
    void pushesToTheChannelAndCountsIt() {
        delivery.broadcast(CHANNEL_ID, message());

        verify(messaging).convertAndSend(eq("/topic/channels/" + CHANNEL_ID), any(ChatLiveMessage.class));
        assertEquals(1.0, meters.counter("chat.delivery.sent").count());
    }

    @Test
    void pushesToOneSessionAndNotToThePerson() {
        delivery.sendToSession(SESSION_ID, message());

        verify(messaging).convertAndSendToUser(eq(SESSION_ID), eq("/queue/messages"),
                any(ChatLiveMessage.class), any(Map.class));
        assertEquals(1.0, meters.counter("chat.delivery.sent").count());
    }

    @Test
    void tellsOnePersonAboutActivityOnTheirChannels() {
        final UUID person = UUID.randomUUID();
        final ChatActivityEvent event = new ChatActivityEvent(CHANNEL_ID, UUID.randomUUID(), UUID.randomUUID(),
                Instant.now());

        delivery.notifyActivity(person, event);

        verify(messaging).convertAndSendToUser(person.toString(), "/queue/chat-activity", event);
        assertEquals(1.0, meters.counter("chat.delivery.sent").count());
    }

    @Test
    void doesNotFailTheSenderWhenTheActivityCannotBeDelivered() {
        doThrow(new MessageDeliveryException("session is gone"))
                .when(messaging).convertAndSendToUser(anyString(), anyString(), any(Object.class));
        final ChatActivityEvent event = new ChatActivityEvent(CHANNEL_ID, UUID.randomUUID(), UUID.randomUUID(),
                Instant.now());

        assertDoesNotThrow(() -> delivery.notifyActivity(UUID.randomUUID(), event));
        assertEquals(1.0, meters.counter("chat.delivery.failed").count());
    }

    @Test
    void countsASessionThatIsNoLongerThereInsteadOfFailingTheSender() {
        doThrow(new MessageDeliveryException("session is gone"))
                .when(messaging).convertAndSend(anyString(), any(Object.class));

        assertDoesNotThrow(() -> delivery.broadcast(CHANNEL_ID, message()));
        assertEquals(1.0, meters.counter("chat.delivery.failed").count());
        assertEquals(0.0, meters.counter("chat.delivery.sent").count());
    }

    private ChatLiveMessage message() {
        return new ChatLiveMessage(UUID.randomUUID(), CHANNEL_ID, UUID.randomUUID(), "hola", Instant.now());
    }
}
