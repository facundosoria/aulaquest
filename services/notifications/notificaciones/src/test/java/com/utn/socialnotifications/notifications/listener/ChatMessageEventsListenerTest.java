package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.socialnotifications.chat.directory.AuthorNames;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.notifications.dto.ChatMessageNotificationDto;
import com.utn.socialnotifications.notifications.dto.ChatNotificationRealtimePayload;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class ChatMessageEventsListenerTest {

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private UserNotificationRepository userNotificationRepository;
    private UserNotificationService userNotificationService;
    private Acknowledgment acknowledgment;
    private AuthorNames names;
    private ChatChannelMuteRepository muteRepository;

    private ChatMessageEventsListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        processedEventRepository = mock(ProcessedEventRepository.class);
        userNotificationRepository = mock(UserNotificationRepository.class);
        userNotificationService = mock(UserNotificationService.class);
        acknowledgment = mock(Acknowledgment.class);
        names = mock(AuthorNames.class);
        muteRepository = mock(ChatChannelMuteRepository.class);
        listener = new ChatMessageEventsListener(objectMapper, processedEventRepository, userNotificationRepository,
                userNotificationService, names, muteRepository);
    }

    @Test
    void mapsApprovedMessageToNotificationDto() {
        UUID eventId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(eventId, payload(
                messageId, roomId, senderId, recipientId, ChatMessageEventsListener.STATUS_APPROVED));

        Optional<ChatMessageNotificationDto> result = listener.toNotificationDto(envelope);

        assertTrue(result.isPresent());
        ChatMessageNotificationDto dto = result.get();
        assertEquals(eventId, dto.notificationId());
        assertEquals(recipientId, dto.recipientId());
        assertEquals(senderId, dto.senderId());
        assertEquals(messageId, dto.messageId());
        assertEquals(roomId, dto.channelId());
        assertEquals(ChatMessageEventsListener.EVENT_TYPE, dto.notificationType());
    }

    @Test
    void aDirectMessageSaysWhoSentItAndNeverWhatItSays() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        when(names.nameOf(senderId, Organizations.ORG_A)).thenReturn(Optional.of("Ana Alumno"));

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(eventId, payload(
                UUID.randomUUID(), UUID.randomUUID(), senderId, UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED))), acknowledgment);

        ArgumentCaptor<UserNotification> saved = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(saved.capture());
        assertEquals("Ana Alumno te envió un mensaje", saved.getValue().getTitle());
        assertEquals("", saved.getValue().getBody());
        assertEquals("{\"author_name\":\"Ana Alumno\",\"group\":false}", saved.getValue().getParams());
        assertEquals(UserNotification.TEXT_SOURCE_SYSTEM, saved.getValue().getTextSource());
    }

    @Test
    void aGroupMessageSaysWhoWroteInTheGroupChat() throws Exception {
        UUID senderId = UUID.randomUUID();
        when(names.nameOf(senderId, Organizations.ORG_A)).thenReturn(Optional.of("Ana Alumno"));
        ObjectNode payload = payload(UUID.randomUUID(), UUID.randomUUID(), senderId, UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("channel_type", "COURSE_GROUP");

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(UUID.randomUUID(), payload)),
                acknowledgment);

        ArgumentCaptor<UserNotification> saved = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(saved.capture());
        assertEquals("Ana Alumno escribió en el chat grupal", saved.getValue().getTitle());
        assertEquals("{\"author_name\":\"Ana Alumno\",\"group\":true}", saved.getValue().getParams());
        assertEquals(UserNotification.TEXT_SOURCE_SYSTEM, saved.getValue().getTextSource());
    }

    @Test
    void mapsCamelCasePayloadAndNamesAGroupMessage() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("messageId", UUID.randomUUID().toString());
        payload.put("roomId", UUID.randomUUID().toString());
        payload.put("authorId", senderId.toString());
        payload.put("recipientId", recipientId.toString());
        payload.put("body", "Hola");
        payload.put("status", ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("notificationType", ChatMessageEventsListener.EVENT_TYPE);
        payload.put("channelType", "COURSE_GROUP");
        payload.put("authorName", "Ana Paz");

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(eventId, payload)), acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        assertEquals("Ana Paz escribió en el chat grupal", notificationCaptor.getValue().getTitle());
        assertEquals("", notificationCaptor.getValue().getBody());
    }

    @Test
    void aGroupMessageLinksToItsCourseRoomNotToADirectChat() throws Exception {
        UUID courseId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("channel_type", "COURSE_GROUP");
        payload.put("course_id", courseId.toString());

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(UUID.randomUUID(), payload)),
                acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        assertEquals("/chat/courses/" + courseId, notificationCaptor.getValue().getTargetUrl());
    }

    @Test
    void aGroupEventFromBeforeTheCourseFieldKeepsTheChannelPath() throws Exception {
        UUID roomId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), roomId, UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("channel_type", "COURSE_GROUP");

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(UUID.randomUUID(), payload)),
                acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        assertEquals("/chat/" + roomId, notificationCaptor.getValue().getTargetUrl());
    }

    @Test
    void dropsSelfNotifications() {
        UUID userId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(UUID.randomUUID(), payload(
                UUID.randomUUID(), UUID.randomUUID(), userId, userId, ChatMessageEventsListener.STATUS_APPROVED));

        assertTrue(listener.toNotificationDto(envelope).isEmpty());
    }

    @Test
    void dropsBlockedMessages() {
        EventEnvelope<JsonNode> envelope = envelope(UUID.randomUUID(), payload(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "BLOCKED"));

        assertTrue(listener.toNotificationDto(envelope).isEmpty());
    }

    @Test
    void consumesValidEventPersistsNotificationAndMarksItProcessed() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(eventId, payload(
                UUID.randomUUID(), roomId, senderId, recipientId,
                ChatMessageEventsListener.STATUS_APPROVED));
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        UserNotification notification = notificationCaptor.getValue();
        assertEquals(eventId, notification.getId());
        assertEquals(recipientId, notification.getUserId());
        assertEquals("chat:direct:" + senderId, notification.getTitle());
        assertEquals("", notification.getBody());
        assertFalse(notification.isRead());
        assertEquals("/chat/" + roomId, notification.getTargetUrl());
        ArgumentCaptor<ChatNotificationRealtimePayload> payloadCaptor =
                ArgumentCaptor.forClass(ChatNotificationRealtimePayload.class);
        verify(userNotificationService).publishReceived(eq(notification), payloadCaptor.capture());
        ChatNotificationRealtimePayload realtime = payloadCaptor.getValue();
        assertEquals(eventId, realtime.notificationId());
        assertEquals(recipientId, realtime.recipientId());
        assertEquals(roomId, realtime.channelId());
        assertEquals("", realtime.preview());
        assertEquals("/chat/" + roomId, realtime.targetUrl());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsDuplicateEventWithoutMappingAgain() throws Exception {
        UUID eventId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(eventId, payload(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED));
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(processedEventRepository, never()).save(any());
        verify(userNotificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void handlesMalformedJsonGracefully() {
        listener.onChatMessageEvent("{ bad-json", acknowledgment);

        verify(processedEventRepository, never()).save(any());
        verify(userNotificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void blank_payload_is_acknowledged_without_work() {
        listener.onChatMessageEvent(" ", acknowledgment);

        verify(processedEventRepository, never()).save(any());
        verify(userNotificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void unsupported_version_is_acknowledged_without_work() throws Exception {
        EventEnvelope<JsonNode> envelope = new EventEnvelope<>(UUID.randomUUID(),
                ChatMessageEventsListener.EVENT_TYPE, 2, Instant.parse("2026-09-27T14:10:00Z"),
                "tema-11-chat", Organizations.ORG_A, payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED));

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(processedEventRepository, never()).save(any());
        verify(userNotificationRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void mapper_drops_wrong_type_or_payload() {
        EventEnvelope<JsonNode> wrongType = new EventEnvelope<>(UUID.randomUUID(), "OTHER", 1,
                Instant.parse("2026-09-27T14:10:00Z"), "tema-11-chat",
                Organizations.ORG_A,
                payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        ChatMessageEventsListener.STATUS_APPROVED));
        EventEnvelope<JsonNode> missingPayload = envelope(UUID.randomUUID(), null);

        assertTrue(listener.toNotificationDto(wrongType).isEmpty());
        assertTrue(listener.toNotificationDto(missingPayload).isEmpty());
    }

    @Test
    void mapper_drops_missing_or_invalid_ids() {
        ObjectNode missingMessageId = payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        missingMessageId.remove("message_id");
        ObjectNode invalidSender = payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        invalidSender.put("author_id", "not-a-uuid");

        assertTrue(listener.toNotificationDto(envelope(UUID.randomUUID(), missingMessageId)).isEmpty());
        assertTrue(listener.toNotificationDto(envelope(UUID.randomUUID(), invalidSender)).isEmpty());
    }

    @Test
    void mapper_uses_event_type_when_notification_type_is_blank() {
        ObjectNode payload = payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("notification_type", " ");

        Optional<ChatMessageNotificationDto> result = listener.toNotificationDto(envelope(UUID.randomUUID(), payload));

        assertTrue(result.isPresent());
        assertEquals(ChatMessageEventsListener.EVENT_TYPE, result.get().notificationType());
    }

    @Test
    void mapper_drops_unexpected_notification_type() {
        ObjectNode payload = payload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ChatMessageEventsListener.STATUS_APPROVED);
        payload.put("notification_type", "OTHER");

        assertTrue(listener.toNotificationDto(envelope(UUID.randomUUID(), payload)).isEmpty());
    }

    @Test
    void silencedConversationDoesNotSaveNotification() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        when(names.nameOf(senderId)).thenReturn(Optional.of("Ana Alumno"));
        when(muteRepository.findByChannelIdAndUserId(roomId, recipientId))
                .thenReturn(Optional.of(new ChatChannelMute(roomId, recipientId, true, Instant.now())));

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(eventId, payload(
                messageId, roomId, senderId, recipientId, ChatMessageEventsListener.STATUS_APPROVED))),
                acknowledgment);

        verify(userNotificationRepository, never()).save(any());
        verify(userNotificationService, never()).publishReceived(any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void unsilencedConversationSavesNotificationNormally() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        when(names.nameOf(senderId)).thenReturn(Optional.of("Ana Alumno"));
        when(muteRepository.findByChannelIdAndUserId(roomId, recipientId))
                .thenReturn(Optional.of(new ChatChannelMute(roomId, recipientId, false, Instant.now())));

        listener.onChatMessageEvent(objectMapper.writeValueAsString(envelope(eventId, payload(
                messageId, roomId, senderId, recipientId, ChatMessageEventsListener.STATUS_APPROVED))),
                acknowledgment);

        verify(userNotificationRepository).save(any());
        verify(userNotificationService).publishReceived(any(), any());
        verify(acknowledgment).acknowledge();
    }

    private EventEnvelope<JsonNode> envelope(final UUID eventId, final JsonNode payload) {
        return new EventEnvelope<>(
                eventId,
                ChatMessageEventsListener.EVENT_TYPE,
                1,
                Instant.parse("2026-09-27T14:10:00Z"),
                "tema-11-chat",
                Organizations.ORG_A,
                payload
        );
    }

    private ObjectNode payload(final UUID messageId,
                                final UUID roomId,
                                final UUID senderId,
                                final UUID recipientId,
                                final String status) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("message_id", messageId.toString());
        payload.put("room_id", roomId.toString());
        payload.put("author_id", senderId.toString());
        payload.put("recipient_id", recipientId.toString());
        payload.put("body", "Hola");
        payload.put("status", status);
        payload.put("notification_type", ChatMessageEventsListener.EVENT_TYPE);
        return payload;
    }
}
