package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.notifications.listener.MarketEventsListener;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Archives active auction notifications and resets affected unread counters. */
@Service
public class MarketNotificationArchiveService {

    /** Class logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MarketNotificationArchiveService.class);

    /** Per-user notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Fail-open unread counter cache. */
    private final UnreadCountCacheService unreadCountCacheService;

    /**
     * Creates the archive service.
     *
     * @param userNotifications per-user notification repository.
     * @param unreadCountCache fail-open unread counter cache.
     */
    public MarketNotificationArchiveService(final UserNotificationRepository userNotifications,
                                            final UnreadCountCacheService unreadCountCache) {
        this.userNotificationRepository = userNotifications;
        this.unreadCountCacheService = unreadCountCache;
    }

    /**
     * Archives auction alerts whose configured end date has passed.
     *
     * @param now current timestamp.
     * @return number of archived rows.
     */
    @Transactional
    public int archiveExpiredAuctions(final Instant now) {
        Instant cutoff = Objects.requireNonNull(now, "now is required");
        List<NotificationOwner> owners = userNotificationRepository.findNotificationOwnersWithExpiredAuctionAlerts(
                MarketEventsListener.AUCTION_START, cutoff);
        int archived = userNotificationRepository.archiveExpiredAuctionAlerts(MarketEventsListener.AUCTION_START, cutoff);
        resetCaches(owners);
        LOGGER.info("Archived expired auction alerts: rows={}, users={}", archived, owners.size());
        return archived;
    }

    /**
     * Archives active auction alerts for one item and organization.
     *
     * @param tradeItemId marketplace trade item identifier.
     * @param organizationId organization owning the item.
     * @return number of archived rows.
     */
    @Transactional
    public int archiveAuctionByTradeItemId(final String tradeItemId, final UUID organizationId) {
        if (tradeItemId == null || tradeItemId.isBlank()) {
            return 0;
        }
        String normalized = tradeItemId.strip();
        UUID scopedOrganizationId = Objects.requireNonNull(organizationId, "organizationId is required");
        List<NotificationOwner> owners = userNotificationRepository.findNotificationOwnersWithAuctionAlertsForTradeItem(
                MarketEventsListener.AUCTION_START, normalized, scopedOrganizationId);
        int archived = userNotificationRepository.archiveAuctionAlertsForTradeItemAndOrganizationId(
                MarketEventsListener.AUCTION_START, normalized, scopedOrganizationId);
        resetCaches(owners);
        LOGGER.info("Archived auction alerts for tradeItemId={} organizationId={}: rows={}, users={}",
                normalized, scopedOrganizationId, archived, owners.size());
        return archived;
    }

    private void resetCaches(final List<NotificationOwner> owners) {
        owners.forEach(owner -> unreadCountCacheService.reset(owner.organizationId(), owner.userId()));
    }
}
