package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.listener.MarketEventsListener;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MarketFanOutServiceTest {

    private UserNotificationRepository userNotificationRepository;
    private UserNotificationService userNotificationService;
    private MarketFanOutService service;

    @BeforeEach
    void setUp() {
        userNotificationRepository = mock(UserNotificationRepository.class);
        userNotificationService = mock(UserNotificationService.class);
        service = new MarketFanOutService(userNotificationRepository, userNotificationService);
    }

    @Test
    void persistsLargeRosterWithOneSaveAllBatchAndNotificationType() {
        List<UUID> recipients = IntStream.range(0, 500)
                .mapToObj(index -> UUID.nameUUIDFromBytes(("student-" + index).getBytes(StandardCharsets.UTF_8)))
                .toList();
        List<UserNotification> savedNotifications = new ArrayList<>();
        when(userNotificationRepository.saveAll(any())).thenAnswer(invocation -> {
            Iterable<UserNotification> rows = invocation.getArgument(0);
            rows.forEach(savedNotifications::add);
            return savedNotifications;
        });

        service.fanOut(recipients, new MarketFanOutService.MarketFanOutRequest(
                "Canje de prueba", "Nuevo item", "/marketplace/course/course-101",
                MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-123", null,
                Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));

        assertEquals(recipients.size(), savedNotifications.size());
        assertEquals(recipients, savedNotifications.stream().map(UserNotification::getUserId).toList());
        assertTrue(savedNotifications.stream()
                .allMatch(notification -> MarketEventsListener.NEW_TRADE_AVAILABLE
                        .equals(notification.getNotificationType())));
        assertTrue(savedNotifications.stream().allMatch(notification -> "offer-123".equals(notification.getTradeItemId())));
        verify(userNotificationRepository).saveAll(any());
        verify(userNotificationService, times(recipients.size())).publishReceived(any(UserNotification.class));
    }

    @Test
    void skipsEmptyRosters() {
        service.fanOut(List.of(), new MarketFanOutService.MarketFanOutRequest(
                "Canje de prueba", "Nuevo item", "/marketplace/course/course-101",
                MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-123", null,
                Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));

        verify(userNotificationRepository, never()).saveAll(any());
        verify(userNotificationService, never()).publishReceived(any(UserNotification.class));
    }
}
