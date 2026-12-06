package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.dto.UserNotificationDTO;
import com.utn.socialnotifications.notifications.dto.UserNotificationsResponse;
import com.utn.socialnotifications.notifications.filter.NotificationFilter;
import com.utn.socialnotifications.notifications.filter.UserNotificationSpecifications;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceCategory;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.notifications.stream.UserNotificationStreamSignal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use cases behind the per-user notification bell: unread count, recent history and read tracking.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class UserNotificationService {

/** Zero-based index of the first page. */
    private static final int FIRST_PAGE = 0;

    /** Marketplace notification types exposed by the trades endpoint. */
    private static final List<String> TRADE_TYPES = List.of(
            "NEW_TRADE_AVAILABLE", "AUCTION_START", "AUCTION_OUTBID",
            "COLLECTIVE_GOAL_PUBLISHED", "COLLECTIVE_GOAL_CLOSING_SOON", "COLLECTIVE_GOAL_FUNDED",
            "COLLECTIVE_GOAL_FAILED", "COLLECTIVE_GOAL_CANCELLED");

    /** Smallest accepted page size. Values below this fall back to the configured default. */
    private static final int MIN_PAGE_SIZE = 1;

    /** Order of a filtered page: newest first, id as a stable tie-breaker. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    /** Persistence for per-user notifications. */
    private final UserNotificationRepository repository;

    /** Fail-open Redis cache for the unread counter, backing the bell badge SLA. */
    private final UnreadCountCacheService cache;

    /** Default and maximum page sizes for the bell listing. */
    private final NotificationPaginationProperties pagination;

    /** Publishes bell changes for delivery after the current transaction commits. */
    private final ApplicationEventPublisher events;

    /** Category catalog, used to file each notification under its bell category. */
    private final NotificationCategoryCatalog categories;

    /**
     * Creates the service without a category catalog; every notification is filed under
     * {@code OTHER}. Kept for tests that do not exercise categories.
     *
     * @param userNotificationRepository persistence for per-user notifications.
     * @param unreadCountCacheService fail-open cache for the unread counter.
     * @param paginationProperties default and maximum page sizes.
     * @param eventPublisher publishes bell changes for the live stream.
     */
    public UserNotificationService(final UserNotificationRepository userNotificationRepository,
                                   final UnreadCountCacheService unreadCountCacheService,
                                   final NotificationPaginationProperties paginationProperties,
                                   final ApplicationEventPublisher eventPublisher) {
        this(userNotificationRepository, unreadCountCacheService, paginationProperties, eventPublisher,
                new NotificationCategoryCatalog());
    }

    /**
     * Creates the service.
     *
     * @param userNotificationRepository persistence for per-user notifications.
     * @param unreadCountCacheService fail-open cache for the unread counter.
     * @param paginationProperties default and maximum page sizes.
     * @param eventPublisher publishes bell changes for the live stream.
     * @param categoryCatalog category catalog used for the {@code category} field and the filter.
     */
    @Autowired
    public UserNotificationService(final UserNotificationRepository userNotificationRepository,
                                   final UnreadCountCacheService unreadCountCacheService,
                                   final NotificationPaginationProperties paginationProperties,
                                   final ApplicationEventPublisher eventPublisher,
                                   final NotificationCategoryCatalog categoryCatalog) {
        this.repository = userNotificationRepository;
        this.cache = unreadCountCacheService;
        this.pagination = paginationProperties;
        this.events = eventPublisher;
        this.categories = categoryCatalog;
    }

    /**
     * Counts unread notifications for a user within one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId caller organization.
     * @return unread notification count.
     */
    @Transactional(readOnly = true)
    public long unreadCount(final UUID userId, final UUID organizationId) {
        return cache.get(organizationId, userId).orElseGet(() -> {
            long count = repository.countByUserIdAndOrganizationIdAndIsReadFalse(userId, organizationId);
            cache.put(organizationId, userId, count);
            return count;
        });
    }

    /**
     * Lists a page of active notifications for a user within one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId caller organization.
     * @param page zero-based page index.
     * @param size requested page size.
     * @param filter validated filter.
     * @return the page content and navigation metadata.
     */
    @Transactional(readOnly = true)
    public UserNotificationsResponse listRecent(final UUID userId, final UUID organizationId,
                                                final Integer page, final Integer size,
                                                final NotificationFilter filter) {
        int appliedPage = normalizePage(page);
        int appliedSize = normalizeSize(size);
        if (filter.isEmpty()) {
            Pageable pageable = PageRequest.of(appliedPage, appliedSize);
            return toResponse(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(
                    userId, organizationId, pageable));
        }
        Pageable pageable = PageRequest.of(appliedPage, appliedSize, NEWEST_FIRST);
        return toResponse(repository.findAll(
                UserNotificationSpecifications.matching(userId, organizationId, filter, categories.snapshot()),
                pageable));
    }

    /**
     * Lists active marketplace notifications for a user in one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId caller organization.
     * @param page zero-based page index.
     * @param size requested page size.
     * @param unreadOnly whether to return unread rows only.
     * @return the page content and navigation metadata.
     */
    @Transactional(readOnly = true)
    public UserNotificationsResponse listTrades(final UUID userId, final UUID organizationId,
                                               final Integer page, final Integer size,
                                               final boolean unreadOnly) {
        int appliedPage = normalizePage(page);
        int appliedSize = normalizeSize(size);
        Pageable pageable = PageRequest.of(appliedPage, appliedSize);
        return toResponse(repository.findActiveTrades(userId, organizationId, TRADE_TYPES, unreadOnly, pageable));
    }

    /**
     * Marks a notification as read only when both user and organization match.
     *
     * @param userId owner user identifier.
     * @param organizationId caller organization.
     * @param notificationId notification identifier.
     * @throws ApiException with a 404 status when no such notification exists in this scope.
     *     A chat message or mention is marked too, but the badge and the streams are left alone.
     */
    @Transactional
    public void markAsRead(final UUID userId, final UUID organizationId, final UUID notificationId) {
        UserNotification notification = repository.findByIdAndUserIdAndOrganizationId(
                        notificationId, userId, organizationId)
                .orElseThrow(ApiException::userNotificationNotFound);
        if (notification.markAsRead() && notification.isShownInBell()) {
            cache.decrement(organizationId, userId);
            publish(organizationId, userId, NotificationStreamEventType.NOTIFICATION_READ,
                    unreadCount(userId, organizationId),
                    toDto(notification));
        }
    }

    /**
     * Marks every unread notification of a user in one organization as read.
     *
     * @param userId owner user identifier.
     * @param organizationId caller organization.
     */
    @Transactional
    public void markAllAsRead(final UUID userId, final UUID organizationId) {
        repository.markAllAsReadByUserIdAndOrganizationId(userId, organizationId);
        cache.reset(organizationId, userId);
        publish(organizationId, userId, NotificationStreamEventType.ALL_NOTIFICATIONS_READ, 0L, null);
    }

    /**
     * Emits {@code NOTIFICATION_RECEIVED} for a notification the caller has already persisted.
     * This method does not insert the row; callers (currently
     * {@code ChallengePublishNotificationService}) call it once per saved
     * {@link UserNotification} right after the insert, inside the same transaction, so the
     * {@code AFTER_COMMIT} listener only fires once the row is actually visible.
     *
     * <p>The unread counter is bumped with {@link UnreadCountCacheService#increment(UUID)}, a
     * single atomic Redis round trip. When the cache was cold (never warmed for this user) or
     * Redis is unavailable, that call returns empty and this method falls back to an
     * authoritative recount from the database, repopulating the cache from that value. Either
     * way the fallback keeps the fail-open contract: a Redis outage never blocks ingestion.
     *
     * @param notification persisted notification owned by one user.
     */
    @Transactional
    public void publishReceived(final UserNotification notification) {
        publishReceived(notification, null);
    }

    /**
     * Emits {@code NOTIFICATION_RECEIVED} with optional structured realtime data.
     *
     * <p>A chat message or mention leaves the badge alone and never reaches the open streams: the chat
     * button counts it. Its signal still goes out, so the personal Telegram copy is sent.</p>
     *
     * @param notification persisted notification owned by one user.
     * @param data optional structured payload for realtime clients.
     */
    @Transactional
    public void publishReceived(final UserNotification notification, final Object data) {
        UUID ownerId = notification.getUserId();
        UUID organizationId = notification.getOrganizationId();
        if (!notification.isShownInBell()) {
            NotificationStreamEvent event = new NotificationStreamEvent(NotificationStreamEventType.NOTIFICATION_RECEIVED,
                    Instant.now(), unreadCount(ownerId, organizationId), toDto(notification), data);
            events.publishEvent(new UserNotificationStreamSignal(organizationId, ownerId, event, false));
            return;
        }
        long unread = cache.increment(organizationId, ownerId).orElseGet(() -> {
            long recomputed = repository.countByUserIdAndOrganizationIdAndIsReadFalse(ownerId, organizationId);
            cache.put(organizationId, ownerId, recomputed);
            return recomputed;
        });
        publish(organizationId, ownerId, NotificationStreamEventType.NOTIFICATION_RECEIVED, unread,
                toDto(notification), data);
    }

    /**
     * Emits {@code NOTIFICATION_UPDATED} for an unread notification whose text the caller changed. The
     * unread count does not change, so the counter cache is left alone.
     *
     * @param notification persisted notification owned by one user.
     */
    @Transactional
    public void publishUpdated(final UserNotification notification) {
        UUID ownerId = notification.getUserId();
        UUID organizationId = notification.getOrganizationId();
        publish(organizationId, ownerId, NotificationStreamEventType.NOTIFICATION_UPDATED,
                unreadCount(ownerId, organizationId), toDto(notification));
    }

    /**
     * Publishes one bell change. Delivery waits until the current transaction commits.
     *
     * @param organizationId organization whose streams should receive the event.
     * @param userId owner user identifier.
     * @param type kind of change.
     * @param unread unread total after the change.
     * @param notification affected notification, or {@code null} for a bulk read.
     */
    private void publish(final UUID organizationId, final UUID userId,
                         final NotificationStreamEventType type, final long unread,
                         final UserNotificationDTO notification) {
        publish(organizationId, userId, type, unread, notification, null);
    }

    private UserNotificationsResponse toResponse(final Page<UserNotification> result) {
        List<UserNotificationDTO> items = result.getContent().stream()
                .map(this::toDto)
                .toList();
        return new UserNotificationsResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext());
    }

    private UserNotificationDTO toDto(final UserNotification notification) {
        return UserNotificationDTO.from(notification,
                NotificationPreferenceCategory.toPalCategory(categories.categoryOf(notification.getNotificationType())));
    }

    private void publish(final UUID organizationId, final UUID userId,
                         final NotificationStreamEventType type, final long unread,
                         final UserNotificationDTO notification, final Object data) {
        NotificationStreamEvent event = new NotificationStreamEvent(type, Instant.now(), unread, notification, data);
        events.publishEvent(new UserNotificationStreamSignal(organizationId, userId, event));
    }

    /**
     * Selects the first page when the caller omits the index or sends a negative one.
     *
     * @param page requested zero-based page index, possibly {@code null}.
     * @return a page index of {@link #FIRST_PAGE} or greater.
     */
    private int normalizePage(final Integer page) {
        if (page == null || page < FIRST_PAGE) {
            return FIRST_PAGE;
        }
        return page;
    }

    /**
     * Clamps a requested page size to the configured range.
     *
     * @param size requested page size, possibly {@code null}.
     * @return a page size between {@link #MIN_PAGE_SIZE} and the configured maximum, inclusive.
     */
    private int normalizeSize(final Integer size) {
        if (size == null || size < MIN_PAGE_SIZE) {
            return pagination.defaultPageSize();
        }
        if (size > pagination.maxPageSize()) {
            return pagination.maxPageSize();
        }
        return size;
    }
}
