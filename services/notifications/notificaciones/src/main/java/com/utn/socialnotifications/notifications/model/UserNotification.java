package com.utn.socialnotifications.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Per-user in-app notification backing the frontend bell: badge count and history.
 *
 * <p>Unlike {@link Notification}, which is a single system-wide feed, every row here belongs to
 * exactly one {@code userId} so the bell can be scoped per caller.
 */
@Entity
@Table(name = "user_notifications")
@SuppressWarnings("PMD.CommentSize")
public class UserNotification {

    /** Title maximum length. Shared with challenge-publish composition. */
    public static final int TITLE_LENGTH = 100;

    /** Body maximum length. Challenge-publish text needs room for title, custom text and due date. */
    public static final int BODY_LENGTH = 512;

    /** Target URL maximum length. */
    public static final int TARGET_URL_LENGTH = 2048;

    /** Notification type maximum length. */
    public static final int NOTIFICATION_TYPE_LENGTH = 50;

    /** Marketplace trade item identifier maximum length. */
    public static final int TRADE_ITEM_ID_LENGTH = 100;

    /** Action type maximum length. */
    public static final int ACTION_TYPE_LENGTH = 64;

    /** Reference key maximum length. */
    public static final int REFERENCE_KEY_LENGTH = 100;

    /** Action label maximum length. */
    public static final int ACTION_LABEL_LENGTH = 120;

    /** Text source maximum length. */
    public static final int TEXT_SOURCE_LENGTH = 20;

    /** System text source indicator. */
    public static final String TEXT_SOURCE_SYSTEM = "SYSTEM";

    /** Custom text source indicator. */
    public static final String TEXT_SOURCE_CUSTOM = "CUSTOM";

    /** Type stored on chat message alerts. */
    public static final String CHAT_MESSAGE_TYPE = "CHAT_MESSAGE_SENT";

    /** Type stored when a group message mentions someone. */
    public static final String CHAT_MENTION_TYPE = "CHAT_MENTION";

    /**
     * Types stored for the personal Telegram copy that never reach the bell: the chat button already
     * counts the unread messages. Message requests and group invitations do stay in the bell.
     * {@code UserNotificationRepository.BELL_ROW} repeats this list in JPQL.
     */
    public static final Set<String> CHAT_ONLY_TYPES = Set.of(CHAT_MESSAGE_TYPE, CHAT_MENTION_TYPE);

    /** Type stored on challenge-publish notifications. */
    public static final String CHALLENGE_PUBLISHED_TYPE = "CHALLENGE_PUBLISHED";

    /** Notification identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Owner of the notification. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Organization owning the recipient and this inbox row. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Short headline shown in the bell. */
    @NotNull
    @Size(max = TITLE_LENGTH)
    @Column(name = "title", nullable = false, length = TITLE_LENGTH)
    private String title;

    /**
     * Notification detail. Grew from 300 to {@value #BODY_LENGTH} characters (migration
     * {@code V11}) so a challenge-publish body can hold the desafío title, the docente's custom
     * text and the due date without truncating the message students actually read.
     */
    @NotNull
    @Size(max = BODY_LENGTH)
    @Column(name = "body", nullable = false, length = BODY_LENGTH)
    private String body;

    /** True once the user opened it. Mapped to the {@code is_read} column. */
    @Column(name = "is_read", nullable = false)
    private boolean read;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Optional deep link the frontend navigates to when the item is clicked. */
    @Size(max = TARGET_URL_LENGTH)
    @Column(name = "target_url", length = TARGET_URL_LENGTH)
    private String targetUrl;

    /**
     * Event type that produced the row, in SCREAMING_SNAKE_CASE. The category filter resolves it
     * through the category catalog. {@code null} only on rows older than migration {@code V42}
     * that could not be backfilled.
     */
    @Size(max = NOTIFICATION_TYPE_LENGTH)
    @Column(name = "notification_type", length = NOTIFICATION_TYPE_LENGTH)
    private String notificationType;

    /** Marketplace trade item identifier, when the row comes from market events. */
    @Size(max = TRADE_ITEM_ID_LENGTH)
    @Column(name = "trade_item_id", length = TRADE_ITEM_ID_LENGTH)
    private String tradeItemId;

    /** Auction end timestamp for automatic alert archival. */
    @Column(name = "auction_ends_at")
    private Instant auctionEndsAt;

    /** True when the notification should be hidden from active bell views. */
    @Column(name = "archived", nullable = false)
    private boolean archived;

    /** Docente that published the desafío, when this row comes from a challenge publish. */
    @Column(name = "docente_id")
    private UUID docenteId;

    /** Published desafío, when this row comes from a challenge publish. */
    @Column(name = "desafio_id")
    private UUID desafioId;

    /** Comisión the desafío was published to, when this row comes from a challenge publish. */
    @Column(name = "comision_id")
    private UUID comisionId;

    /** Action type for actionable notifications. */
    @Size(max = ACTION_TYPE_LENGTH)
    @Column(name = "action_type", length = ACTION_TYPE_LENGTH)
    private String actionType;

    /** Button label or action text for actionable notifications. */
    @Size(max = ACTION_LABEL_LENGTH)
    @Column(name = "action_label", length = ACTION_LABEL_LENGTH)
    private String actionLabel;

    /** Structured payload JSON for actionable notifications. */
    @Column(name = "action_payload", columnDefinition = "TEXT")
    private String actionPayload;

    /** Timestamp when the action was executed, or null if pending. */
    @Column(name = "action_executed_at")
    private Instant actionExecutedAt;

    /** Lowercased, accent-free {@code title body}, matched by the bell search. */
    @Column(name = "search_text", length = NotificationSearchText.MAX_LENGTH)
    private String searchText;

    /**
     * Domain key the notification refers to, such as a terms version code. Lets a later event
     * archive the notifications it supersedes.
     */
    @Column(name = "reference_key", length = REFERENCE_KEY_LENGTH)
    private String referenceKey;

    /** Event that produced a fanned-out notification; makes a retried page skip existing rows. */
    @Column(name = "source_event_id")
    private UUID sourceEventId;

    /** Structured parameters JSON for client localization. */
    @Column(name = "params", columnDefinition = "TEXT")
    private String params;

    /** Source of the notification text ("SYSTEM" or "CUSTOM"). */
    @Size(max = TEXT_SOURCE_LENGTH)
    @Column(name = "text_source", length = TEXT_SOURCE_LENGTH)
    private String textSource = TEXT_SOURCE_SYSTEM;

    /**
     * Identifiers copied onto a challenge-publish notification.
     *
     * @param docenteId docente that published the desafío.
     * @param desafioId published desafío.
     * @param comisionId comisión the desafío was published to.
     */
    public record ChallengePublishContext(UUID docenteId, UUID desafioId, UUID comisionId) {
    }

    /**
     * Identifiers copied onto a marketplace notification.
     *
     * @param notificationType persisted market notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @param auctionEndsAt auction end timestamp, or {@code null} for non-auction rows.
     */
    public record MarketContext(String notificationType, String tradeItemId, Instant auctionEndsAt) {
    }

    /**
     * Required by JPA.
     */
    protected UserNotification() {
        // Required by JPA.
    }

    /**
     * Creates a user notification for an owner in one organization.
     *
     * @param notificationId notification identifier, required.
     * @param owner owner account and organization, required.
     * @param notificationTitle short headline, required.
     * @param notificationBody notification detail, required.
     * @param notificationRead read flag.
     * @param createdTimestamp creation timestamp, required.
     * @param notificationTargetUrl optional deep link, may be {@code null}.
     */
    private UserNotification(final UUID notificationId,
                             final NotificationOwner owner,
                             final String notificationTitle,
                             final String notificationBody,
                             final boolean notificationRead,
                             final Instant createdTimestamp,
                             final String notificationTargetUrl) {
        this.id = Objects.requireNonNull(notificationId, "id is required");
        NotificationOwner notificationOwner = Objects.requireNonNull(owner, "owner is required");
        this.userId = Objects.requireNonNull(notificationOwner.userId(), "userId is required");
        this.organizationId = Objects.requireNonNull(notificationOwner.organizationId(), "organizationId is required");
        this.title = Objects.requireNonNull(notificationTitle, "title is required");
        this.body = Objects.requireNonNull(notificationBody, "body is required");
        this.read = notificationRead;
        this.createdAt = Objects.requireNonNull(createdTimestamp, "createdAt is required");
        this.targetUrl = notificationTargetUrl;
        this.searchText = NotificationSearchText.of(notificationTitle, notificationBody);
    }

    /**
     * Creates an unread notification tagged with the event type and organization that produced it.
     *
     * @param notificationId notification identifier, required.
     * @param owner owner account and event organization.
     * @param notificationTitle short headline, required.
     * @param notificationBody notification detail, required.
     * @param notificationTargetUrl optional deep link, may be {@code null}.
     * @param createdTimestamp creation timestamp, required.
     * @param eventType event type; blank or longer than the column is stored as {@code null}.
     * @return the unsaved notification.
     */
    public static UserNotification forEventScoped(final UUID notificationId,
                                                  final NotificationOwner owner,
                                                  final String notificationTitle,
                                                  final String notificationBody,
                                                  final String notificationTargetUrl,
                                                  final Instant createdTimestamp,
                                                  final String eventType) {
        UserNotification notification = new UserNotification(notificationId, owner,
                notificationTitle, notificationBody, false, createdTimestamp, notificationTargetUrl);
        notification.notificationType = normalizeType(eventType);
        return notification;
    }

    /**
     * Creates a referenced notice for an owner in the event organization.
     *
     * @param notificationId notification identifier.
     * @param owner recipient and organization.
     * @param content rendered content.
     * @param createdTimestamp creation time.
     * @param source event type, domain key and event id.
     * @return the unsaved notification.
     */
    public static UserNotification forReference(final UUID notificationId,
                                                final NotificationOwner owner,
                                                final ReferencedContent content,
                                                final Instant createdTimestamp,
                                                final ReferenceSource source) {
        UserNotification notification = forEventScoped(notificationId, owner, content.title(), content.body(),
                content.targetUrl(), createdTimestamp, source.eventType());
        String reference = source.referenceKey();
        if (reference != null && !reference.isBlank() && reference.length() <= REFERENCE_KEY_LENGTH) {
            notification.referenceKey = reference;
        }
        notification.sourceEventId = source.eventId();
        return notification;
    }

    /**
     * Rendered content of a referenced notification.
     *
     * @param title short headline.
     * @param body notification detail.
     * @param targetUrl deep link, may be {@code null}.
     */
    public record ReferencedContent(String title, String body, String targetUrl) {
    }

    /**
     * Origin of a referenced notification.
     *
     * @param eventType event type that produced it.
     * @param referenceKey domain key, such as a terms version code; blank or oversized is stored as null.
     * @param eventId id of the event that produced it.
     */
    public record ReferenceSource(String eventType, String referenceKey, UUID eventId) {
    }

    /**
     * Keeps a type the column can hold. A truncated type would never match the category catalog,
     * so an oversized one is dropped instead.
     *
     * @param eventType raw event type.
     * @return the type, or {@code null} when blank or too long.
     */
    private static String normalizeType(final String eventType) {
        if (eventType == null || eventType.isBlank() || eventType.length() > NOTIFICATION_TYPE_LENGTH) {
            return null;
        }
        return eventType;
    }

    /**
     * Creates an unread challenge notification in its event organization.
     *
     * @param notificationId notification identifier.
     * @param owner student account and organization owning the event.
     * @param notificationTitle short headline, already truncated.
     * @param notificationBody composed body, already truncated.
     * @param notificationTargetUrl deep link to the desafío.
     * @param createdTimestamp creation timestamp.
     * @param context docente, desafío and comisión identifiers.
     * @return the unsaved notification.
     */
    public static UserNotification forChallengePublishScoped(final UUID notificationId,
                                                             final NotificationOwner owner,
                                                             final String notificationTitle,
                                                             final String notificationBody,
                                                             final String notificationTargetUrl,
                                                             final Instant createdTimestamp,
                                                             final ChallengePublishContext context) {
        UserNotification notification = forEventScoped(notificationId, owner, notificationTitle,
                notificationBody, notificationTargetUrl, createdTimestamp, CHALLENGE_PUBLISHED_TYPE);
        notification.docenteId = context.docenteId();
        notification.desafioId = context.desafioId();
        notification.comisionId = context.comisionId();
        return notification;
    }

    /**
     * Creates a chat notification in its event organization.
     *
     * @param notificationId notification identifier.
     * @param ownerId recipient user identifier.
     * @param organizationId event organization.
     * @param notificationTitle short headline, already truncated.
     * @param notificationBody message excerpt, already sanitized and truncated.
     * @param notificationTargetUrl deep link to the chat room.
     * @param createdTimestamp creation timestamp.
     * @return the unsaved notification.
     */
    public static UserNotification forChatMessage(final UUID notificationId,
                                                   final UUID ownerId,
                                                   final UUID organizationId,
                                                   final String notificationTitle,
                                                   final String notificationBody,
                                                   final String notificationTargetUrl,
                                                   final Instant createdTimestamp) {
        return forChatMessageScoped(notificationId, new NotificationOwner(ownerId, organizationId), notificationTitle,
                notificationBody, notificationTargetUrl, createdTimestamp, CHAT_MESSAGE_TYPE);
    }

    /**
     * Creates a typed chat notification in its event organization.
     *
     * @param notificationId notification identifier.
     * @param owner recipient account and event organization.
     * @param notificationTitle short headline, already truncated.
     * @param notificationBody message excerpt, already sanitized and truncated.
     * @param notificationTargetUrl deep link to the chat view.
     * @param createdTimestamp creation timestamp.
     * @param eventType notification type stored on the row.
     * @return the unsaved notification.
     */
    public static UserNotification forChatMessageScoped(final UUID notificationId,
                                                        final NotificationOwner owner,
                                                        final String notificationTitle,
                                                        final String notificationBody,
                                                        final String notificationTargetUrl,
                                                        final Instant createdTimestamp,
                                                        final String eventType) {
        return forEventScoped(notificationId, owner, notificationTitle, notificationBody,
                notificationTargetUrl, createdTimestamp, eventType);
    }

    /**
     * Creates a marketplace notification in its event organization.
     *
     * @param notificationId notification identifier.
     * @param owner recipient account and event organization.
     * @param notificationTitle short headline, already truncated.
     * @param notificationBody message body, already truncated.
     * @param notificationTargetUrl deep link to the marketplace view.
     * @param createdTimestamp creation timestamp.
     * @param context marketplace identifiers copied from the consumed event.
     * @return the unsaved notification.
     */
    public static UserNotification forMarketNotificationScoped(final UUID notificationId,
                                                               final NotificationOwner owner,
                                                               final String notificationTitle,
                                                               final String notificationBody,
                                                               final String notificationTargetUrl,
                                                               final Instant createdTimestamp,
                                                               final MarketContext context) {
        UserNotification notification = forEventScoped(notificationId, owner,
                notificationTitle, notificationBody, notificationTargetUrl, createdTimestamp, context.notificationType());
        notification.tradeItemId = context.tradeItemId();
        notification.auctionEndsAt = context.auctionEndsAt();
        return notification;
    }

    /**
     * Whether the bell shows this row and counts it in its badge.
     *
     * @return {@code false} for a chat message or mention, which only the chat button counts.
     */
    public boolean isShownInBell() {
        return notificationType == null || !CHAT_ONLY_TYPES.contains(notificationType);
    }

    /**
     * Marks the notification as read. Safe to call more than once: the second call is a no-op.
     *
     * @return {@code true} when the flag flipped from unread to read; {@code false} when it was already read.
     */
    public boolean markAsRead() {
        if (read) {
            return false;
        }
        read = true;
        return true;
    }

    /**
     * Rewrites the text of a grouped notice, such as "you have N grades to review", and refreshes the
     * text the bell search matches. The row keeps its read flag, owner and creation time.
     *
     * @param newTitle short headline, required.
     * @param newBody notification detail, required.
     */
    public void updateContent(final String newTitle, final String newBody) {
        this.title = Objects.requireNonNull(newTitle, "title is required");
        this.body = Objects.requireNonNull(newBody, "body is required");
        this.searchText = NotificationSearchText.of(newTitle, newBody);
    }

    /**
     * Gets the notification identifier.
     *
     * @return notification identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the owner user identifier.
     *
     * @return owner user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the owning organization.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the title.
     *
     * @return title.
     */
    public String getTitle() {
        return title;
    }

    /**
     * Gets the body.
     *
     * @return body.
     */
    public String getBody() {
        return body;
    }

    /**
     * Returns whether the notification was read.
     *
     * @return true when read.
     */
    public boolean isRead() {
        return read;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the target URL.
     *
     * @return target URL, or {@code null} when the notification has no deep link.
     */
    public String getTargetUrl() {
        return targetUrl;
    }

    /**
     * Gets the domain notification type.
     *
     * @return notification type, or {@code null} on legacy rows that could not be backfilled.
     */
    public String getNotificationType() {
        return notificationType;
    }

    /**
     * Sets the domain notification type.
     *
     * @param newNotificationType notification type to set.
     */
    public void setNotificationType(final String newNotificationType) {
        this.notificationType = newNotificationType;
    }

    /**
     * Gets the normalized text the bell search matches.
     *
     * @return search text, or {@code null} on rows not yet backfilled.
     */
    public String getSearchText() {
        return searchText;
    }

    /**
     * Gets the marketplace trade item identifier.
     *
     * @return trade item identifier, or {@code null} for non-market rows.
     */
    public String getTradeItemId() {
        return tradeItemId;
    }

    /**
     * Gets the auction end timestamp used for alert archival.
     *
     * @return auction end timestamp, or {@code null} for non-auction rows.
     */
    public Instant getAuctionEndsAt() {
        return auctionEndsAt;
    }

    /**
     * Returns whether this row is hidden from active notification views.
     *
     * @return true when archived.
     */
    public boolean isArchived() {
        return archived;
    }

    /**
     * Gets the domain key the notification refers to.
     *
     * @return reference key, or {@code null}.
     */
    public String getReferenceKey() {
        return referenceKey;
    }

    /**
     * Gets the event that produced a fanned-out notification.
     *
     * @return source event id, or {@code null}.
     */
    public UUID getSourceEventId() {
        return sourceEventId;
    }

    /**
     * Gets the docente identifier when the notification comes from a challenge publish.
     *
     * @return docente identifier, or {@code null}.
     */
    public UUID getDocenteId() {
        return docenteId;
    }

    /**
     * Gets the desafío identifier when the notification comes from a challenge publish.
     *
     * @return desafío identifier, or {@code null}.
     */
    public UUID getDesafioId() {
        return desafioId;
    }

    /**
     * Gets the comisión identifier when the notification comes from a challenge publish.
     *
     * @return comisión identifier, or {@code null}.
     */
    public UUID getComisionId() {
        return comisionId;
    }

    /**
     * Sets the comisión identifier.
     *
     * @param newComisionId comisión identifier to set.
     */
    public void setComisionId(final UUID newComisionId) {
        this.comisionId = newComisionId;
    }

    /**
     * Sets the read flag.
     *
     * @param newRead read flag to set.
     */
    public void setRead(final boolean newRead) {
        this.read = newRead;
    }

    /**
     * Gets the action type.
     *
     * @return action type, or {@code null}.
     */
    public String getActionType() {
        return actionType;
    }

    /**
     * Sets the action type.
     *
     * @param newActionType action type to set.
     */
    public void setActionType(final String newActionType) {
        this.actionType = newActionType;
    }

    /**
     * Gets the action label.
     *
     * @return action label, or {@code null}.
     */
    public String getActionLabel() {
        return actionLabel;
    }

    /**
     * Sets the action label.
     *
     * @param newActionLabel action label to set.
     */
    public void setActionLabel(final String newActionLabel) {
        this.actionLabel = newActionLabel;
    }

    /**
     * Gets the action payload.
     *
     * @return action payload JSON, or {@code null}.
     */
    public String getActionPayload() {
        return actionPayload;
    }

    /**
     * Sets the action payload.
     *
     * @param newActionPayload action payload JSON to set.
     */
    public void setActionPayload(final String newActionPayload) {
        this.actionPayload = newActionPayload;
    }

    /**
     * Gets the timestamp when the action was executed.
     *
     * @return execution timestamp, or {@code null}.
     */
    public Instant getActionExecutedAt() {
        return actionExecutedAt;
    }

    /**
     * Sets the timestamp when the action was executed.
     *
     * @param newActionExecutedAt execution timestamp to set.
     */
    public void setActionExecutedAt(final Instant newActionExecutedAt) {
        this.actionExecutedAt = newActionExecutedAt;
    }

    /**
     * Gets the structured parameters JSON for client localization.
     *
     * @return parameters JSON, or {@code null}.
     */
    public String getParams() {
        return params;
    }

    /**
     * Sets the structured parameters JSON for client localization.
     *
     * @param newParams parameters JSON to set.
     */
    public void setParams(final String newParams) {
        this.params = newParams;
    }

    /**
     * Gets the text source ("SYSTEM" or "CUSTOM").
     *
     * @return text source, or {@code null}.
     */
    public String getTextSource() {
        return textSource;
    }

    /**
     * Sets the text source ("SYSTEM" or "CUSTOM").
     *
     * @param newTextSource text source to set.
     */
    public void setTextSource(final String newTextSource) {
        this.textSource = newTextSource;
    }

    /**
     * Assigns localization parameters and text source for frontend i18n.
     *
     * @param paramsJson structured parameters JSON.
     * @param source text source indicator ("SYSTEM" or "CUSTOM").
     */
    public void withLocalization(final String paramsJson, final String source) {
        this.params = paramsJson;
        this.textSource = source != null && !source.isBlank() ? source : TEXT_SOURCE_SYSTEM;
    }
}
