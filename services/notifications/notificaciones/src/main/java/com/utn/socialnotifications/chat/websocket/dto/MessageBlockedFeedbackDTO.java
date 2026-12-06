package com.utn.socialnotifications.chat.websocket.dto;

import com.utn.socialnotifications.chat.model.ModerationCopy;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Opaque feedback DTO sent exclusively to the message author when a message is blocked (HU 4/4 / T01).
 *
 * <p>Strict opacity contract: must NEVER expose internal details such as severity,
 * detected categories, confidence scores, or triggered rules to the client.</p>
 *
 * <p>{@code code} and {@code params} follow the common error contract: the frontend picks the
 * translated text by {@code code}. {@code displayMessage} is deprecated and kept until the frontend
 * stops reading it.</p>
 *
 * @param messageId unique identifier of the persisted blocked message.
 * @param clientMessageId client-generated identifier used for matching provisional local UI state.
 * @param channelId destination channel identifier.
 * @param deliveryStatus delivery outcome enum string, always {@code BLOCKED}.
 * @param displayMessage deprecated: neutral Spanish text; the frontend should translate {@code code}.
 * @param timestamp instant when the feedback was issued (UTC).
 * @param code error code, always {@code NOTIFICATIONS_CHAT_MESSAGE_BLOCKED}.
 * @param params message, channel and client ids, camelCase keys.
 */
@SuppressWarnings("PMD.CommentSize")
public record MessageBlockedFeedbackDTO(
        UUID messageId,
        UUID clientMessageId,
        UUID channelId,
        String deliveryStatus,
        String displayMessage,
        Instant timestamp,
        String code,
        Map<String, Object> params
) {

    /** Standard immutable display text mandated by RF-CHT-12. */
    public static final String STANDARD_DISPLAY_MESSAGE = ModerationCopy.DELETED;

    /** Delivery status value representing blocked state. */
    public static final String STATUS_BLOCKED = "BLOCKED";

    /**
     * Factory method creating the standard feedback DTO.
     *
     * @param messageId blocked message id.
     * @param clientMessageId client correlation id.
     * @param channelId target channel id.
     * @param params contract params of the refusal.
     * @return constructed feedback payload.
     */
    public static MessageBlockedFeedbackDTO standard(final UUID messageId,
                                                     final UUID clientMessageId,
                                                     final UUID channelId,
                                                     final Map<String, Object> params) {
        return new MessageBlockedFeedbackDTO(
                messageId,
                clientMessageId,
                channelId,
                STATUS_BLOCKED,
                STANDARD_DISPLAY_MESSAGE,
                Instant.now(),
                NotificationsErrorCode.NOTIFICATIONS_CHAT_MESSAGE_BLOCKED.name(),
                Map.copyOf(params)
        );
    }

    /**
     * Factory method creating the standard feedback DTO with the ids as params.
     *
     * @param messageId blocked message id.
     * @param clientMessageId client correlation id.
     * @param channelId target channel id.
     * @return constructed feedback payload.
     */
    public static MessageBlockedFeedbackDTO standard(final UUID messageId,
                                                     final UUID clientMessageId,
                                                     final UUID channelId) {
        return standard(messageId, clientMessageId, channelId, Map.of("messageId", String.valueOf(messageId)));
    }
}
