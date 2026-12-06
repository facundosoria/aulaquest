package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.listener.MarketEventsListener;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MarketNotificationArchiveServiceTest {

    private UserNotificationRepository userNotificationRepository;
    private UnreadCountCacheService cacheService;
    private MarketNotificationArchiveService service;

    @BeforeEach
    void setUp() {
        userNotificationRepository = mock(UserNotificationRepository.class);
        cacheService = mock(UnreadCountCacheService.class);
        service = new MarketNotificationArchiveService(userNotificationRepository, cacheService);
    }

    @Test
    void archivesExpiredAuctionsAndResetsAffectedUsers() {
        Instant now = Instant.parse("2026-10-03T16:00:00Z");
        UUID firstUser = UUID.randomUUID();
        UUID secondUser = UUID.randomUUID();
        when(userNotificationRepository.findNotificationOwnersWithExpiredAuctionAlerts(
                MarketEventsListener.AUCTION_START, now)).thenReturn(List.of(
                new NotificationOwner(firstUser, Organizations.ORG_A),
                new NotificationOwner(secondUser, Organizations.ORG_A)));
        when(userNotificationRepository.archiveExpiredAuctionAlerts(MarketEventsListener.AUCTION_START, now))
                .thenReturn(3);

        int archived = service.archiveExpiredAuctions(now);

        assertEquals(3, archived);
        verify(cacheService).reset(Organizations.ORG_A, firstUser);
        verify(cacheService).reset(Organizations.ORG_A, secondUser);
    }

    @Test
    void archivesAuctionByTradeItemAndResetsAffectedUsers() {
        UUID userId = UUID.randomUUID();
        when(userNotificationRepository.findNotificationOwnersWithAuctionAlertsForTradeItem(
                MarketEventsListener.AUCTION_START, "auction-123", Organizations.ORG_A))
                .thenReturn(List.of(new NotificationOwner(userId,
                        Organizations.ORG_A)));
        when(userNotificationRepository.archiveAuctionAlertsForTradeItemAndOrganizationId(
                MarketEventsListener.AUCTION_START, "auction-123", Organizations.ORG_A))
                .thenReturn(1);

        int archived = service.archiveAuctionByTradeItemId(" auction-123 ", Organizations.ORG_A);

        assertEquals(1, archived);
        verify(cacheService).reset(Organizations.ORG_A, userId);
    }

    @Test
    void archivesOnlyTheRequestedOrganizationAndResetsItsCache() {
        UUID organizationId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(userNotificationRepository.findNotificationOwnersWithAuctionAlertsForTradeItem(
                MarketEventsListener.AUCTION_START, "auction-123", organizationId))
                .thenReturn(List.of(new NotificationOwner(userId, organizationId)));
        when(userNotificationRepository.archiveAuctionAlertsForTradeItemAndOrganizationId(
                MarketEventsListener.AUCTION_START, "auction-123", organizationId)).thenReturn(1);

        int archived = service.archiveAuctionByTradeItemId("auction-123", organizationId);

        assertEquals(1, archived);
        verify(cacheService).reset(organizationId, userId);
    }

    @Test
    void ignoresBlankTradeItemIds() {
        int archived = service.archiveAuctionByTradeItemId(" ", Organizations.ORG_A);

        assertEquals(0, archived);
        verify(userNotificationRepository, never()).archiveAuctionAlertsForTradeItemAndOrganizationId(
                MarketEventsListener.AUCTION_START, "", Organizations.ORG_A);
    }

    @Test
    void rejectsAnArchiveWithoutOrganization() {
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> service.archiveAuctionByTradeItemId("auction-123", null));
        verify(userNotificationRepository, never()).archiveAuctionAlertsForTradeItemAndOrganizationId(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }
}
