package com.utn.socialnotifications.notifications.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.notifications.model.UserNotification;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * API representation of a per-user notification.
 *
 * @param id notification identifier.
 * @param userId owner user identifier.
 * @param title short headline.
 * @param body notification detail.
 * @param isRead whether it was already opened.
 * @param createdAt creation timestamp.
 * @param targetUrl optional deep link, may be {@code null}.
 * @param notificationType event type that produced it, {@code null} on legacy rows.
 * @param category category it is filed under in the bell filter; {@code OTHER} when none applies.
 * @param actionType optional actionable type, or null.
 * @param actionLabel optional button label, or null.
 * @param actionPayload optional structured payload, or null.
 * @param actionExecutedAt moment the action was executed, or null.
 * @param params optional structured parameters for client localization, or null.
 * @param textSource optional text source indicator ("SYSTEM" or "CUSTOM"), or null.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record UserNotificationDTO(
        UUID id,
        UUID userId,
        String title,
        String body,
        boolean isRead,
        Instant createdAt,
        String targetUrl,
        String notificationType,
        String category,
        @JsonProperty("action_type") @JsonAlias("actionType")
        String actionType,
        @JsonProperty("action_label") @JsonAlias("actionLabel")
        String actionLabel,
        @JsonProperty("action_payload") @JsonAlias("actionPayload")
        String actionPayload,
        @JsonProperty("action_executed_at") @JsonAlias("actionExecutedAt")
        Instant actionExecutedAt,
        @JsonProperty("params")
        Map<String, Object> params,
        @JsonProperty("text_source") @JsonAlias("textSource")
        String textSource) {

    /** JSON mapper for template parameters. */
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    /** Type reference for template parameters map. */
    private static final TypeReference<Map<String, Object>> PARAMS_TYPE = new TypeReference<>() { };

    /**
     * Backward-compatible constructor for notifications without action fields or categories.
     *
     * @param notificationId notification identifier.
     * @param ownerId owner user identifier.
     * @param notificationTitle short headline.
     * @param notificationBody notification detail.
     * @param opened whether it was already opened.
     * @param createdTimestamp creation timestamp.
     * @param linkUrl optional deep link, may be {@code null}.
     */
    public UserNotificationDTO(final UUID notificationId,
                               final UUID ownerId,
                               final String notificationTitle,
                               final String notificationBody,
                               final boolean opened,
                               final Instant createdTimestamp,
                               final String linkUrl) {
        this(notificationId, ownerId, notificationTitle, notificationBody, opened,
                createdTimestamp, linkUrl, null, null, null, null, null, null, null, null);
    }

    /**
     * Builds the API representation of a persisted notification without category.
     *
     * @param entity persisted notification.
     * @return API representation.
     */
    public static UserNotificationDTO from(final UserNotification entity) {
        return from(entity, null);
    }

    /**
     * Builds the API representation of a persisted notification.
     *
     * <p>Title and body are returned as stored plain text. Writers strip markup before insert, and
     * escaping again here would turn {@code &} into {@code &amp;} in the JSON the bell prints.
     * {@code targetUrl} is a safe path or http(s) URL, or {@code null}.
     *
     * @param entity persisted notification.
     * @param category category resolved from the catalog for the entity's type.
     * @return API representation.
     */
    public static UserNotificationDTO from(final UserNotification entity, final String category) {
        return new UserNotificationDTO(
                entity.getId(),
                entity.getUserId(),
                entity.getTitle(),
                entity.getBody(),
                entity.isRead(),
                entity.getCreatedAt(),
                TargetUrlNormalizer.normalize(entity.getTargetUrl()),
                entity.getNotificationType(),
                category,
                entity.getActionType(),
                entity.getActionLabel(),
                entity.getActionPayload(),
                entity.getActionExecutedAt(),
                parseParams(entity.getParams()),
                entity.getTextSource());
    }

    /**
     * Indicates whether this notification has an executable action pending execution.
     *
     * @return true if an action is available and not yet executed.
     */
    @JsonProperty("is_actionable")
    public boolean isActionable() {
        return actionType != null && !actionType.isBlank() && actionExecutedAt == null;
    }

    /**
     * Parses stored template parameters JSON into a map.
     *
     * @param rawJson JSON string, or null.
     * @return parsed parameters map, or null.
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private static Map<String, Object> parseParams(final String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(rawJson, PARAMS_TYPE);
        } catch (Exception ex) {
            return null;
        }
    }
}
