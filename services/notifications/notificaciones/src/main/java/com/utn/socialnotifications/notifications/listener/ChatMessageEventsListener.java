package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.AuthorNames;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.dto.ChatMessageNotificationDto;
import com.utn.socialnotifications.notifications.dto.ChatNotificationRealtimePayload;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.NotificationRecipientResolver;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes chat message events and maps approved messages to notification DTOs.
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class ChatMessageEventsListener {

    /** Dedicated consumer group for in-app chat notifications. */
    public static final String GROUP_ID = "tpi-notifications-chat-messages";

    /** Supported event type. */
    static final String EVENT_TYPE = "CHAT_MESSAGE_SENT";

    /** Approved moderation status. */
    static final String STATUS_APPROVED = "APPROVED";

    /** Bell title prefix the webapp turns into a sentence with the sender's name. */
    static final String TITLE_PREFIX = "chat:";

    /** Supported event contract version. */
    private static final int SUPPORTED_VERSION = 1;

    /** Type reference for envelope with JsonNode payload. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE =
            new TypeReference<>() { };

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatMessageEventsListener.class);

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /** Processed events store for idempotency. */
    private final ProcessedEventRepository processedEventRepository;

    /** User notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Badge/SSE publisher. */
    private final UserNotificationService userNotificationService;

    /** Confirms chat recipients belong to the event organization. */
    private final NotificationRecipientResolver recipientResolver;

    /** Display names of the senders, from Users. */
    private final AuthorNames authorNames;

    /** Mute preferences repository (HU-16). */
    private final ChatChannelMuteRepository muteRepository;

    /** In-app category preferences. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the listener (backward-compatible constructor).
     *
     * @param mapper JSON mapper.
     * @param processedEvents processed events repository.
     * @param userNotifications user notification repository.
     * @param userNotificationsService badge/SSE service.
     * @param names display names of the senders.
     */
    public ChatMessageEventsListener(final ObjectMapper mapper,
                                     final ProcessedEventRepository processedEvents,
                                     final UserNotificationRepository userNotifications,
                                     final UserNotificationService userNotificationsService,
                                     final AuthorNames names) {
        this(mapper, processedEvents, userNotifications, userNotificationsService, null, names, null, null);
    }

    /**
     * Creates the listener with organization recipient validation.
     *
     * @param mapper JSON mapper.
     * @param processedEvents processed events repository.
     * @param userNotifications user notification repository.
     * @param userNotificationsService badge/SSE service.
     * @param recipients resolver that confirms recipient membership.
     * @param names display names of the senders.
     */
    public ChatMessageEventsListener(final ObjectMapper mapper,
                                     final ProcessedEventRepository processedEvents,
                                     final UserNotificationRepository userNotifications,
                                     final UserNotificationService userNotificationsService,
                                     final NotificationRecipientResolver recipients,
                                     final AuthorNames names) {
        this(mapper, processedEvents, userNotifications, userNotificationsService, recipients, names, null, null);
    }

    /**
     * Creates the listener with mute checking (HU-16).
     *
     * @param mapper JSON mapper.
     * @param processedEvents processed events repository.
     * @param userNotifications user notification repository.
     * @param userNotificationsService badge/SSE service.
     * @param names display names of the senders.
     * @param mutes mute repository.
     */
    public ChatMessageEventsListener(final ObjectMapper mapper,
                                     final ProcessedEventRepository processedEvents,
                                     final UserNotificationRepository userNotifications,
                                     final UserNotificationService userNotificationsService,
                                     final AuthorNames names,
                                     final ChatChannelMuteRepository mutes) {
        this(mapper, processedEvents, userNotifications, userNotificationsService, null, names, mutes, null);
    }

    /**
     * Creates the production listener with recipient validation, mute and preference checks.
     *
     * @param mapper JSON mapper.
     * @param processedEvents processed events repository.
     * @param userNotifications user notification repository.
     * @param userNotificationsService badge/SSE service.
     * @param recipients resolver that confirms recipient membership.
     * @param names display names of the senders.
     * @param mutes mute repository.
     * @param preferences in-app category preferences.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    @Autowired
    public ChatMessageEventsListener(final ObjectMapper mapper,
                                     final ProcessedEventRepository processedEvents,
                                     final UserNotificationRepository userNotifications,
                                     final UserNotificationService userNotificationsService,
                                     final NotificationRecipientResolver recipients,
                                     final AuthorNames names,
                                     @Autowired(required = false) final ChatChannelMuteRepository mutes,
                                     @Autowired(required = false) final NotificationPreferenceService preferences) {
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.processedEventRepository = Objects.requireNonNull(processedEvents, "processedEvents must not be null");
        this.userNotificationRepository = Objects.requireNonNull(userNotifications, "userNotifications must not be null");
        this.userNotificationService = Objects.requireNonNull(userNotificationsService,
                "userNotificationsService must not be null");
        this.recipientResolver = recipients;
        this.authorNames = Objects.requireNonNull(names, "names must not be null");
        this.muteRepository = mutes;
        this.preferenceService = preferences;
    }

    /**
     * Consumes chat events from Kafka.
     *
     * @param rawPayload raw JSON message string.
     * @param acknowledgment manual Kafka acknowledgment.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.chat-events:chat.events}",
            groupId = "${app.kafka.consumer.notifications.chat-messages-group:tpi-notifications-chat-messages}")
    public void onChatMessageEvent(final String rawPayload, final Acknowledgment acknowledgment) {
        if (rawPayload == null || rawPayload.isBlank()) {
            acknowledgment.acknowledge();
            return;
        }

        final EventEnvelope<JsonNode> envelope;
        try {
            envelope = objectMapper.readValue(rawPayload, ENVELOPE_TYPE);
        } catch (JsonProcessingException ex) {
            LOGGER.error("Failed to deserialize chat message event envelope: {}", rawPayload, ex);
            acknowledgment.acknowledge();
            return;
        }

        if (envelope == null || envelope.eventType() == null) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_VERSION) {
            LOGGER.warn("Unsupported chat eventVersion {} for eventId {}. Skipping.",
                    envelope.eventVersion(), envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventId() != null && processedEventRepository.existsById(envelope.eventId())) {
            LOGGER.debug("Chat event {} was already processed, skipping", envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }

        final Optional<ChatMessageNotificationDto> notification = toNotificationDto(envelope);
        notification.ifPresent(dto -> deliver(envelope, dto));

        if (envelope.eventId() != null) {
            processedEventRepository.save(new ProcessedEvent(envelope.eventId(), Instant.now(), GROUP_ID));
        }
        acknowledgment.acknowledge();
    }

    /**
     * Stores the bell notification of one chat message, unless the recipient is outside the event's
     * organization or muted the channel.
     *
     * @param envelope event being handled.
     * @param dto notification the event describes.
     */
    private void deliver(final EventEnvelope<JsonNode> envelope, final ChatMessageNotificationDto dto) {
        if (recipientResolver != null
                && recipientResolver.resolveRecipients(envelope, java.util.List.of(dto.recipientId())).isEmpty()) {
            return;
        }
        final UUID organizationId = recipientResolver == null
                ? EventOrganization.require(envelope.organizationId())
                : recipientResolver.resolveOrganization(envelope);
        if (isMuted(dto.channelId(), dto.recipientId())) {
            LOGGER.debug("Channel {} is muted for recipient {}, skipping notification",
                    dto.channelId(), dto.recipientId());
            return;
        }
        persistNotification(dto, envelope.timestamp(), organizationId);
    }

    /**
     * Checks if a channel is muted for a recipient (HU-16).
     *
     * @param channelId channel identifier.
     * @param recipientId recipient identifier.
     * @return true if muted.
     */
    private boolean isMuted(final UUID channelId, final UUID recipientId) {
        if (muteRepository == null || channelId == null || recipientId == null) {
            return false;
        }
        return muteRepository.findByChannelIdAndUserId(channelId, recipientId)
                .map(ChatChannelMute::isMuted)
                .orElse(false);
    }

    /**
     * Maps a chat event to the notification it produces.
     *
     * @param envelope parsed event envelope.
     * @return the notification, or empty when the event is not an approved message for another user.
     */
    Optional<ChatMessageNotificationDto> toNotificationDto(final EventEnvelope<JsonNode> envelope) {
        if (!EVENT_TYPE.equals(envelope.eventType())) {
            return Optional.empty();
        }
        final JsonNode payload = envelope.payload();
        if (payload == null || !STATUS_APPROVED.equalsIgnoreCase(text(payload, "status"))) {
            return Optional.empty();
        }

        final UUID senderId = uuid(payload, "author_id", "authorId");
        final UUID recipientId = uuid(payload, "recipient_id", "recipientId");
        if (senderId == null || recipientId == null || senderId.equals(recipientId)) {
            return Optional.empty();
        }

        final UUID messageId = uuid(payload, "message_id", "messageId");
        final UUID channelId = uuid(payload, "room_id", "roomId");
        if (messageId == null || channelId == null || envelope.eventId() == null) {
            return Optional.empty();
        }

        final String notificationType = Optional.ofNullable(text(payload, "notification_type", "notificationType"))
                .filter(value -> !value.isBlank())
                .orElse(envelope.eventType());
        if (!EVENT_TYPE.equals(notificationType)) {
            return Optional.empty();
        }
        return Optional.of(new ChatMessageNotificationDto(
                envelope.eventId(),
                recipientId,
                senderId,
                messageId,
                channelId,
                notificationType,
                text(payload, "channel_type", "channelType"),
                text(payload, "author_name", "authorName"),
                uuid(payload, "course_id", "courseId")
        ));
    }

    private void persistNotification(final ChatMessageNotificationDto dto, final Instant timestamp,
                                     final UUID organizationId) {
        if (preferenceService != null
                && !preferenceService.isCategoryEnabled(dto.recipientId(), dto.notificationType())) {
            LOGGER.info("Skipped chat bell for recipient={} because MENSAJES is disabled", dto.recipientId());
            return;
        }
        // The bell says who wrote, never what: the message stays in the chat, for its members.
        final String body = "";
        final String targetUrl = TargetUrlNormalizer.normalize(dto.targetPath());
        final Instant createdAt = timestamp != null ? timestamp : Instant.now();
        final Optional<String> authorName = resolveAuthorName(dto, organizationId);
        final UserNotification notification = UserNotification.forChatMessage(
                dto.notificationId(),
                dto.recipientId(),
                organizationId,
                bellTitle(dto, authorName),
                body,
                targetUrl,
                createdAt
        );
        final Map<String, Object> params = new LinkedHashMap<>();
        authorName.ifPresent(name -> params.put("author_name", name));
        params.put("group", dto.isGroup());
        try {
            notification.withLocalization(objectMapper.writeValueAsString(params),
                    UserNotification.TEXT_SOURCE_SYSTEM);
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Failed to serialize params for chat notification {}", dto.notificationId(), ex);
            notification.withLocalization(null, UserNotification.TEXT_SOURCE_SYSTEM);
        }
        userNotificationRepository.save(notification);
        userNotificationService.publishReceived(notification, new ChatNotificationRealtimePayload(
                dto.notificationId(),
                dto.recipientId(),
                dto.senderId(),
                dto.messageId(),
                dto.channelId(),
                body,
                targetUrl,
                createdAt
        ));
        LOGGER.debug("Persisted chat notification {}", dto.notificationId());
    }

    /**
     * Resolves the author name for a chat message event.
     *
     * @param dto mapped chat notification.
     * @param organizationId organization of the event.
     * @return display name if found, empty otherwise.
     */
    private Optional<String> resolveAuthorName(final ChatMessageNotificationDto dto, final UUID organizationId) {
        return Optional.ofNullable(dto.authorName())
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .or(() -> authorNames == null ? Optional.empty()
                        : authorNames.nameOf(dto.senderId(), organizationId));
    }

    /**
     * Title stored for the bell; the message body remains in chat.
     *
     * @param dto mapped chat notification.
     * @param name resolved author name if present.
     * @return title that fits the notification column.
     */
    private String bellTitle(final ChatMessageNotificationDto dto, final Optional<String> name) {
        final boolean group = dto.isGroup();
        if (name.isPresent()) {
            final String sentence = name.get() + (group
                    ? " escribió en el chat grupal" : " te envió un mensaje");
            return TextLimiter.truncate(sentence, UserNotification.TITLE_LENGTH);
        }
        return TITLE_PREFIX + (group ? "group:" : "direct:") + dto.senderId();
    }

    private UUID uuid(final JsonNode payload, final String... fieldNames) {
        final String value = text(payload, fieldNames);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            LOGGER.debug("Invalid UUID in chat message payload: {}", value);
            return null;
        }
    }

    private String text(final JsonNode payload, final String... fieldNames) {
        if (payload == null || fieldNames == null) {
            return null;
        }
        for (String fieldName : fieldNames) {
            if (fieldName == null) {
                continue;
            }
            final JsonNode node = payload.get(fieldName);
            if (node != null && !node.isNull() && !node.asText().isBlank()) {
                return node.asText();
            }
        }
        return null;
    }
}
