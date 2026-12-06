package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.filter.NotificationFilter;
import com.utn.socialnotifications.notifications.dto.UserNotificationsResponse;
import com.utn.socialnotifications.notifications.listener.MarketEventsListener;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.notifications.stream.UserNotificationStreamSignal;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

class UserNotificationServiceTest {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private static final int MAX_PAGE_SIZE = 50;

    private static final UUID TEST_ORGANIZATION_ID = Organizations.ORG_A;

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UnreadCountCacheService cache = mock(UnreadCountCacheService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final UserNotificationService service = new UserNotificationService(
            repository, cache, new NotificationPaginationProperties(DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE), events);
    private final UUID userId = UUID.randomUUID();

    @Test
    void unreadCountReturnsCachedValueWithoutQueryingRepository() {
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(4L));

        long count = service.unreadCount(userId, TEST_ORGANIZATION_ID);

        assertEquals(4L, count);
        verify(repository, never()).countByUserIdAndOrganizationIdAndIsReadFalse(userId, TEST_ORGANIZATION_ID);
    }

    @Test
    void unreadCountFallsBackToRepositoryOnCacheMissAndRepopulatesCache() {
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.empty());
        when(repository.countByUserIdAndOrganizationIdAndIsReadFalse(userId, TEST_ORGANIZATION_ID)).thenReturn(4L);

        long count = service.unreadCount(userId, TEST_ORGANIZATION_ID);

        assertEquals(4L, count);
        verify(cache).put(TEST_ORGANIZATION_ID, userId, 4L);
    }

    @Test
    void listRecentUsesRequestedPageAndSizeWhenValid() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                false, Instant.now(), null);
        Pageable requested = PageRequest.of(0, 10);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(notification), requested, 25));

        UserNotificationsResponse response = service.listRecent(userId, TEST_ORGANIZATION_ID,
                0, 10, NotificationFilter.none());

        assertEquals(1, response.items().size());
        assertEquals(0, response.page());
        assertEquals(10, response.size());
        assertEquals(25L, response.total());
        assertEquals(3, response.totalPages());
        assertTrue(response.hasNext());
        verify(repository, never()).countByUserId(userId);
    }

    @Test
    void listRecentUsesDefaultsWhenPageAndSizeAreMissing() {
        Pageable requested = PageRequest.of(0, DEFAULT_PAGE_SIZE);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 0));

        UserNotificationsResponse response = service.listRecent(userId, TEST_ORGANIZATION_ID,
                null, null, NotificationFilter.none());

        assertEquals(0, response.page());
        assertEquals(DEFAULT_PAGE_SIZE, response.size());
        assertEquals(0, response.totalPages());
        assertFalse(response.hasNext());
        verify(repository).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested);
    }

    @Test
    void listRecentTreatsNegativePageAsFirstPage() {
        Pageable requested = PageRequest.of(0, 10);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 0));

        service.listRecent(userId, TEST_ORGANIZATION_ID, -1, 10, NotificationFilter.none());

        verify(repository).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested);
    }

    @Test
    void listRecentFallsBackToDefaultWhenSizeTooLow() {
        Pageable requested = PageRequest.of(0, DEFAULT_PAGE_SIZE);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 0));

        service.listRecent(userId, TEST_ORGANIZATION_ID, 0, 0, NotificationFilter.none());

        verify(repository).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested);
    }

    @Test
    void listRecentClampsSizeAboveMaximum() {
        Pageable requested = PageRequest.of(0, MAX_PAGE_SIZE);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 0));

        service.listRecent(userId, TEST_ORGANIZATION_ID, 0, 100, NotificationFilter.none());

        verify(repository).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested);
    }

    @Test
    void listRecentReturnsEmptyPageWhenRequestedPageIsPastTheEnd() {
        Pageable requested = PageRequest.of(5, DEFAULT_PAGE_SIZE);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 3));

        UserNotificationsResponse response = service.listRecent(userId, TEST_ORGANIZATION_ID,
                5, DEFAULT_PAGE_SIZE, NotificationFilter.none());

        assertEquals(0, response.items().size());
        assertEquals(5, response.page());
        assertEquals(3L, response.total());
        assertFalse(response.hasNext());
    }

    @Test
    void listTradesFiltersMarketTypesAndUnreadFlag() {
        Pageable requested = PageRequest.of(0, 10);
        UserNotification notification = UserNotification.forMarketNotificationScoped(
                UUID.randomUUID(), new NotificationOwner(userId, Organizations.ORG_A), "Canje", "Nuevo item", "/marketplace/course/course-101",
                Instant.now(), new UserNotification.MarketContext(
                        MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-123", null));
        List<String> expectedTypes = List.of(
                MarketEventsListener.NEW_TRADE_AVAILABLE, MarketEventsListener.AUCTION_START,
                MarketEventsListener.AUCTION_OUTBID,
                MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, MarketEventsListener.COLLECTIVE_GOAL_CLOSING_SOON,
                MarketEventsListener.COLLECTIVE_GOAL_FUNDED, MarketEventsListener.COLLECTIVE_GOAL_FAILED,
                MarketEventsListener.COLLECTIVE_GOAL_CANCELLED);
        when(repository.findActiveTrades(userId, TEST_ORGANIZATION_ID, expectedTypes, true, requested))
                .thenReturn(new PageImpl<>(List.of(notification), requested, 1));

        UserNotificationsResponse response = service.listTrades(userId, TEST_ORGANIZATION_ID, 0, 10, true);

        assertEquals(1, response.items().size());
        assertEquals(1L, response.total());
        verify(repository).findActiveTrades(userId, TEST_ORGANIZATION_ID, expectedTypes, true, requested);
    }

    @Test
    void markAsReadFlipsFoundNotificationAndDecrementsCache() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                false, Instant.now(), null);
        when(repository.findByIdAndUserIdAndOrganizationId(notification.getId(), userId, TEST_ORGANIZATION_ID))
                .thenReturn(Optional.of(notification));
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(2L));

        service.markAsRead(userId, TEST_ORGANIZATION_ID, notification.getId());

        assertTrue(notification.isRead());
        verify(cache).decrement(TEST_ORGANIZATION_ID, userId);
        UserNotificationStreamSignal signal = publishedSignal();
        assertEquals(NotificationStreamEventType.NOTIFICATION_READ, signal.event().type());
        assertEquals(2L, signal.event().unreadCount());
        assertEquals(notification.getId(), signal.event().notification().id());
    }

    @Test
    void markAsReadThrowsNotFoundWhenMissing() {
        UUID notificationId = UUID.randomUUID();
        when(repository.findByIdAndUserIdAndOrganizationId(notificationId, userId, TEST_ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.markAsRead(userId, TEST_ORGANIZATION_ID, notificationId));
        verify(events, never()).publishEvent(any());
    }

    @Test
    void markAsReadIsIdempotentWhenAlreadyReadAndDoesNotTouchCache() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                true, Instant.now(), null);
        when(repository.findByIdAndUserIdAndOrganizationId(notification.getId(), userId, TEST_ORGANIZATION_ID))
                .thenReturn(Optional.of(notification));

        service.markAsRead(userId, TEST_ORGANIZATION_ID, notification.getId());

        assertTrue(notification.isRead());
        verify(cache, never()).decrement(TEST_ORGANIZATION_ID, userId);
        verify(events, never()).publishEvent(any());
    }

    @Test
    void markAllAsReadDelegatesToRepositoryAndResetsCache() {
        service.markAllAsRead(userId, TEST_ORGANIZATION_ID);

        verify(repository).markAllAsReadByUserIdAndOrganizationId(userId, TEST_ORGANIZATION_ID);
        verify(cache).reset(TEST_ORGANIZATION_ID, userId);
        UserNotificationStreamSignal signal = publishedSignal();
        assertEquals(NotificationStreamEventType.ALL_NOTIFICATIONS_READ, signal.event().type());
        assertEquals(0L, signal.event().unreadCount());
        assertNull(signal.event().notification());
    }

    @Test
    void publishReceivedUsesTheAtomicIncrementWhenTheCacheIsWarm() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                false, Instant.now(), "/target");
        when(cache.increment(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(5L));

        service.publishReceived(notification);

        verify(repository, never()).countByUserIdAndOrganizationIdAndIsReadFalse(userId, TEST_ORGANIZATION_ID);
        verify(cache, never()).put(any(), any(), anyLong());
        UserNotificationStreamSignal signal = publishedSignal();
        assertEquals(userId, signal.userId());
        assertEquals(NotificationStreamEventType.NOTIFICATION_RECEIVED, signal.event().type());
        assertEquals(5L, signal.event().unreadCount());
        assertEquals(notification.getId(), signal.event().notification().id());
    }

    @Test
    void publishUpdatedEmitsNotificationUpdatedWithoutTouchingTheCounter() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                false, Instant.now(), "/target");
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(7L));

        service.publishUpdated(notification);

        verify(cache, never()).increment(any(), any());
        verify(cache, never()).decrement(any(), any());
        UserNotificationStreamSignal signal = publishedSignal();
        assertEquals(NotificationStreamEventType.NOTIFICATION_UPDATED, signal.event().type());
        assertEquals(7L, signal.event().unreadCount());
        assertEquals(notification.getId(), signal.event().notification().id());
    }

    @Test
    void publishReceivedFallsBackToRepositoryRecountWhenTheCacheIsCold() {
        UserNotification notification = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "Title", "Body",
                false, Instant.now(), "/target");
        when(cache.increment(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.empty());
        when(repository.countByUserIdAndOrganizationIdAndIsReadFalse(userId, TEST_ORGANIZATION_ID)).thenReturn(4L);

        service.publishReceived(notification);

        verify(cache).put(TEST_ORGANIZATION_ID, userId, 4L);
        UserNotificationStreamSignal signal = publishedSignal();
        assertEquals(NotificationStreamEventType.NOTIFICATION_RECEIVED, signal.event().type());
        assertEquals(4L, signal.event().unreadCount());
        assertEquals(notification.getId(), signal.event().notification().id());
    }

    @Test
    void unreadCountRespondsWithinBudgetOnAWarmCache() {
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(4L));

        for (int i = 0; i < 100; i++) {
            service.unreadCount(userId, TEST_ORGANIZATION_ID);
        }
        long start = System.nanoTime();
        long count = service.unreadCount(userId, TEST_ORGANIZATION_ID);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals(4L, count);
        assertTrue(elapsedMs < 50, "Warm-cache unread-count took " + elapsedMs + " ms, budget is 50 ms");
        verify(repository, never()).countByUserIdAndOrganizationIdAndIsReadFalse(userId, TEST_ORGANIZATION_ID);
    }

    private UserNotificationStreamSignal publishedSignal() {
        ArgumentCaptor<UserNotificationStreamSignal> captor = ArgumentCaptor.forClass(UserNotificationStreamSignal.class);
        verify(events).publishEvent(captor.capture());
        return captor.getValue();
    }

    @Test
    void filteredListUsesTheSpecificationNewestFirst() {
        Pageable expected = PageRequest.of(0, 10, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), expected, 0));

        service.listRecent(userId, TEST_ORGANIZATION_ID,
                0, 10, new NotificationFilter(Set.of("CHAT"), true, null, null, List.of()));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(Specification.class), pageable.capture());
        assertEquals(expected, pageable.getValue());
        verify(repository, never()).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(any(), any(), any());
    }

    @Test
    void emptyFilterKeepsTheOriginalQuery() {
        Pageable requested = PageRequest.of(0, 10);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(), requested, 0));

        service.listRecent(userId, TEST_ORGANIZATION_ID, 0, 10, NotificationFilter.none());

        verify(repository).findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested);
        verify(repository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    void itemsCarryTheirTypeAndCategory() {
        NotificationCategoryCatalog catalog = new NotificationCategoryCatalog();
        catalog.refresh(new CategoryCatalogSnapshot(List.of(new CategoryView("CHAT", "Mensajes", 30, true, false,
                "system", Instant.EPOCH, List.of(UserNotification.CHAT_MESSAGE_TYPE)))));
        UserNotificationService categorized = new UserNotificationService(repository, cache,
                new NotificationPaginationProperties(DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE), events, catalog);
        UserNotification chat = UserNotification.forChatMessageScoped(UUID.randomUUID(), new NotificationOwner(userId, Organizations.ORG_A), "t", "b", "/chat/r",
                Instant.now(), UserNotification.CHAT_MESSAGE_TYPE);
        UserNotification legacy = NotificationFixtures.userNotification(UUID.randomUUID(), userId, "t", "b", false, Instant.now(), null);
        Pageable requested = PageRequest.of(0, DEFAULT_PAGE_SIZE);
        when(repository.findByUserIdAndOrganizationIdOrderByCreatedAtDesc(userId, TEST_ORGANIZATION_ID, requested))
                .thenReturn(new PageImpl<>(List.of(chat, legacy), requested, 2));

        UserNotificationsResponse response = categorized.listRecent(userId, TEST_ORGANIZATION_ID,
                null, null, NotificationFilter.none());

        assertEquals("MENSAJES", response.items().get(0).category());
        assertEquals(UserNotification.CHAT_MESSAGE_TYPE, response.items().get(0).notificationType());
        assertEquals("SISTEMA", response.items().get(1).category());
        assertNull(response.items().get(1).notificationType());
    }

    @Test
    void aChatMessageLeavesTheBadgeAloneAndOnlyFeedsTheTelegramCopy() {
        UserNotification message = chatRow(UserNotification.CHAT_MESSAGE_TYPE);
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(3L));

        service.publishReceived(message);

        verify(cache, never()).increment(TEST_ORGANIZATION_ID, userId);
        UserNotificationStreamSignal signal = publishedSignal();
        assertFalse(signal.shownInBell());
        assertEquals(NotificationStreamEventType.NOTIFICATION_RECEIVED, signal.event().type());
        assertEquals(3L, signal.event().unreadCount());
        assertEquals(message.getId(), signal.event().notification().id());
    }

    @Test
    void aMentionLeavesTheBadgeAlone() {
        when(cache.get(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(0L));

        service.publishReceived(chatRow(UserNotification.CHAT_MENTION_TYPE));

        verify(cache, never()).increment(TEST_ORGANIZATION_ID, userId);
        assertFalse(publishedSignal().shownInBell());
    }

    @Test
    void aMessageRequestStillCountsInTheBell() {
        when(cache.increment(TEST_ORGANIZATION_ID, userId)).thenReturn(Optional.of(1L));

        service.publishReceived(chatRow("CHAT_MESSAGE_REQUEST"));

        verify(cache).increment(TEST_ORGANIZATION_ID, userId);
        UserNotificationStreamSignal signal = publishedSignal();
        assertTrue(signal.shownInBell());
        assertEquals(1L, signal.event().unreadCount());
    }

    @Test
    void readingAChatMessageMarksItWithoutTouchingTheBadgeOrTheStreams() {
        UserNotification message = chatRow(UserNotification.CHAT_MESSAGE_TYPE);
        when(repository.findByIdAndUserIdAndOrganizationId(message.getId(), userId, TEST_ORGANIZATION_ID))
                .thenReturn(Optional.of(message));

        service.markAsRead(userId, TEST_ORGANIZATION_ID, message.getId());

        assertTrue(message.isRead());
        verify(cache, never()).decrement(TEST_ORGANIZATION_ID, userId);
        verify(events, never()).publishEvent(any());
    }

    private UserNotification chatRow(final String type) {
        return UserNotification.forChatMessageScoped(UUID.randomUUID(),
                new NotificationOwner(userId, TEST_ORGANIZATION_ID), "t", "", "/chat/r", Instant.now(), type);
    }
}
