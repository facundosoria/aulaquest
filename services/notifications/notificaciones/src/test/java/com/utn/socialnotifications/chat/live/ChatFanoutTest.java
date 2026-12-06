package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;

class ChatFanoutTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID MESSAGE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();

    private StringRedisTemplate redis;
    private ChatDelivery delivery;
    private ChatMessageRepository messages;
    private ObjectMapper mapper;
    private SimpleMeterRegistry meters;
    private ChatFanout fanout;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        delivery = mock(ChatDelivery.class);
        messages = mock(ChatMessageRepository.class);
        mapper = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        meters = new SimpleMeterRegistry();
        fanout = new ChatFanout(redis, mapper, delivery, messages, "chat-service", meters,
                new ChatRedisGuard(meters));
    }

    @Test
    void theLiveLineCarriesThePeopleTheMessageMentions() {
        UUID bruno = UUID.randomUUID();
        when(messages.findMentionedUserIds(MESSAGE_ID)).thenReturn(java.util.List.of(bruno));

        fanout.onMessageStored(stored());

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(java.util.List.of(bruno), line.getValue().mentions());
    }

    @Test
    void theLiveLineCarriesWhoTheMessageAnswers() {
        final UUID parentId = UUID.randomUUID();
        when(messages.findById(parentId)).thenReturn(Optional.of(
                ChatFixtures.message(parentId, CHANNEL_ID, AUTHOR_ID, "prueba", false, Instant.now())));

        fanout.onMessageStored(new ChatMessageStored(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, "probando", Instant.now(),
                parentId, "QUOTE"));

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(new ReplyReference(parentId, "QUOTE", AUTHOR_ID, "prueba", true), line.getValue().replyTo());
    }

    @Test
    void theLiveLineSaysWhenABroadcastDeliveredTheMessage() {
        fanout.onMessageStored(new ChatMessageStored(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, "aviso", Instant.now(),
                null, null, null, null, true));

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertTrue(line.getValue().broadcast());
    }

    @Test
    void aMessageTypedInTheRoomIsNotMarkedAsBroadcast() {
        fanout.onMessageStored(stored());

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(false, line.getValue().broadcast());
    }

    @Test
    void aMessageThatAnswersNothingCarriesNoQuoteAndReadsNoParent() {
        fanout.onMessageStored(stored());

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(null, line.getValue().replyTo());
        verify(messages, never()).findById(any(UUID.class));
    }

    @Test
    void theQuoteSaysTheParentIsGoneWhenItCannotBeRead() {
        final UUID parentId = UUID.randomUUID();
        when(messages.findById(parentId)).thenReturn(Optional.empty());

        fanout.onMessageStored(new ChatMessageStored(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, "probando", Instant.now(),
                parentId, "QUOTE"));

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(new ReplyReference(parentId, "QUOTE", null, null, false), line.getValue().replyTo());
    }

    @Test
    void theOtherReplicasDeliverTheQuoteToo() {
        final UUID parentId = UUID.randomUUID();
        when(messages.findById(parentId)).thenReturn(Optional.of(
                ChatFixtures.message(parentId, CHANNEL_ID, AUTHOR_ID, "prueba", false, Instant.now())));
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(ChatMessage.builder().id(MESSAGE_ID)
                .channelId(CHANNEL_ID).author(AUTHOR_ID, AuthorRole.STUDENT).content("probando")
                .replyTo(parentId, ReplyType.QUOTE).moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(Instant.now()).build()));

        fanout.onMessage(announcement("another-node"), null);

        ArgumentCaptor<ChatLiveMessage> line = ArgumentCaptor.forClass(ChatLiveMessage.class);
        verify(delivery).broadcast(eq(CHANNEL_ID), line.capture());
        assertEquals(new ReplyReference(parentId, "QUOTE", AUTHOR_ID, "prueba", true), line.getValue().replyTo());
    }

    @Test
    void deliversHereAndAnnouncesTheMessageToTheOtherReplicas() throws Exception {
        fanout.onMessageStored(stored());

        verify(delivery).broadcast(eq(CHANNEL_ID), any(ChatLiveMessage.class));
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq("chat:fanout:" + CHANNEL_ID), payload.capture());
        ChatFanoutEnvelope published = mapper.readValue(payload.getValue(), ChatFanoutEnvelope.class);
        assertAll(
                () -> assertEquals(ChatFanout.SCHEMA_VERSION, published.schemaVersion()),
                () -> assertEquals(CHANNEL_ID, published.channelId()),
                () -> assertEquals(MESSAGE_ID, published.messageId()),
                () -> assertEquals("chat-service", published.nodeId().substring(0, "chat-service".length())));
    }

    @Test
    void doesNotPutTheMessageTextOnRedis() throws Exception {
        fanout.onMessageStored(stored());

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(anyString(), payload.capture());
        assertEquals(false, payload.getValue().contains("hola"));
    }

    @Test
    void aSendIsNeverBlockedByARedisThatIsDown() {
        doThrow(new QueryTimeoutException("redis is gone"))
                .when(redis).convertAndSend(anyString(), any());

        assertDoesNotThrow(() -> fanout.onMessageStored(stored()));
        verify(delivery).broadcast(eq(CHANNEL_ID), any(ChatLiveMessage.class));
    }

    @Test
    void deliversWhatAnotherReplicaAnnounced() {
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", false, Instant.now())));

        fanout.onMessage(announcement("another-node"), null);

        verify(delivery).broadcast(eq(CHANNEL_ID), any(ChatLiveMessage.class));
    }

    @Test
    void ignoresItsOwnEcho() {
        fanout.onMessageStored(stored());
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(anyString(), payload.capture());

        fanout.onMessage(new DefaultMessage("chat:fanout".getBytes(StandardCharsets.UTF_8),
                payload.getValue().getBytes(StandardCharsets.UTF_8)), null);

        verify(messages, never()).findById(any(UUID.class));
        verify(delivery).broadcast(eq(CHANNEL_ID), any(ChatLiveMessage.class));
    }

    @Test
    void doesNotDeliverAMessageThatIsOutOfTheRoom() {
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", true, Instant.now())));

        fanout.onMessage(announcement("another-node"), null);

        verify(delivery, never()).broadcast(any(UUID.class), any(ChatLiveMessage.class));
    }

    @Test
    void dropsAPayloadOfAnotherSchemaVersion() {
        String foreign = "{\"schemaVersion\":99,\"nodeId\":\"another-node\",\"channelId\":\""
                + CHANNEL_ID + "\",\"messageId\":\"" + MESSAGE_ID + "\"}";

        fanout.onMessage(new DefaultMessage("chat:fanout".getBytes(StandardCharsets.UTF_8),
                foreign.getBytes(StandardCharsets.UTF_8)), null);

        verify(messages, never()).findById(any(UUID.class));
        verify(delivery, never()).broadcast(any(UUID.class), any(ChatLiveMessage.class));
    }

    @Test
    void survivesAPayloadItCannotRead() {
        assertDoesNotThrow(() -> fanout.onMessage(new DefaultMessage(
                "chat:fanout".getBytes(StandardCharsets.UTF_8),
                "not json".getBytes(StandardCharsets.UTF_8)), null));
        verify(delivery, never()).broadcast(any(UUID.class), any(ChatLiveMessage.class));
    }

    @Test
    void countsWhatItPublishedAndWhatItCouldNot() {
        fanout.onMessageStored(stored());
        assertEquals(1.0, meters.counter("chat.fanout.published").count());
        assertEquals(0.0, meters.counter("chat.fanout.failed").count());

        doThrow(new QueryTimeoutException("redis is gone")).when(redis).convertAndSend(anyString(), any());
        fanout.onMessageStored(stored());

        assertEquals(1.0, meters.counter("chat.fanout.failed").count());
    }

    @Test
    void recordsHowLongAnotherReplicaTookToDeliver() {
        long sentAt = System.currentTimeMillis() - 25;
        String body = "{\"schemaVersion\":" + ChatFanout.SCHEMA_VERSION + ",\"nodeId\":\"another-node\""
                + ",\"channelId\":\"" + CHANNEL_ID + "\",\"messageId\":\"" + MESSAGE_ID + "\""
                + ",\"publishedAtEpochMilli\":" + sentAt + "}";
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", false, Instant.now())));

        fanout.onMessage(new DefaultMessage("chat:fanout".getBytes(StandardCharsets.UTF_8),
                body.getBytes(StandardCharsets.UTF_8)), null);

        assertTrue(meters.get("chat.fanout.latency").timer().count() >= 1);
        assertTrue(meters.get("chat.fanout.latency").timer().totalTime(TimeUnit.MILLISECONDS) >= 25);
    }

    @Test
    void tellsTheMembersOfTheChannelAboutTheActivityOfAStoredMessage() {
        final Instant createdAt = Instant.now();

        fanout.onMessageStored(new ChatMessageStored(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, "hola", createdAt));

        verify(delivery).announceActivity(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, createdAt);
    }

    @Test
    void theActivityIsAnnouncedEvenWhenRedisIsDown() {
        doThrow(new QueryTimeoutException("redis is gone"))
                .when(redis).convertAndSend(anyString(), any());

        assertDoesNotThrow(() -> fanout.onMessageStored(stored()));
        verify(delivery).announceActivity(eq(CHANNEL_ID), eq(MESSAGE_ID), eq(AUTHOR_ID), any(Instant.class));
    }

    @Test
    void theOtherReplicasAnnounceTheActivityToTheirOwnSessionsToo() {
        final Instant createdAt = Instant.now();
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", false, createdAt)));

        fanout.onMessage(announcement("another-node"), null);

        verify(delivery).announceActivity(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, createdAt);
    }

    @Test
    void doesNotAnnounceTheActivityOfAMessageThatIsOutOfTheRoom() {
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", true, Instant.now())));

        fanout.onMessage(announcement("another-node"), null);

        verify(delivery, never()).announceActivity(any(UUID.class), any(UUID.class), any(UUID.class),
                any(Instant.class));
    }

    @Test
    void doesNotAnnounceTheActivityOfItsOwnEchoTwice() {
        fanout.onMessageStored(stored());
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(anyString(), payload.capture());

        fanout.onMessage(new DefaultMessage("chat:fanout".getBytes(StandardCharsets.UTF_8),
                payload.getValue().getBytes(StandardCharsets.UTF_8)), null);

        verify(delivery).announceActivity(eq(CHANNEL_ID), eq(MESSAGE_ID), eq(AUTHOR_ID), any(Instant.class));
    }

    @Test
    void countsWhatAnotherReplicaAnnounced() {
        when(messages.findById(MESSAGE_ID)).thenReturn(Optional.of(
                ChatFixtures.message(MESSAGE_ID, CHANNEL_ID, AUTHOR_ID, "hola", false, Instant.now())));

        fanout.onMessage(announcement("another-node"), null);

        assertEquals(1.0, meters.counter("chat.fanout.received").count());
    }

    private ChatMessageStored stored() {
        return new ChatMessageStored(CHANNEL_ID, MESSAGE_ID, AUTHOR_ID, "hola", Instant.now());
    }

    private DefaultMessage announcement(final String nodeId) {
        String body = "{\"schemaVersion\":" + ChatFanout.SCHEMA_VERSION + ",\"nodeId\":\"" + nodeId
                + "\",\"channelId\":\"" + CHANNEL_ID + "\",\"messageId\":\"" + MESSAGE_ID + "\"}";
        return new DefaultMessage("chat:fanout".getBytes(StandardCharsets.UTF_8),
                body.getBytes(StandardCharsets.UTF_8));
    }
}
