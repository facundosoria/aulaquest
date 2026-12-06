package com.utn.socialnotifications.notifications.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserNotificationRetentionJobTest {

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);

    private final Instant now = Instant.parse("2026-10-24T12:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneId.of("UTC"));

    @BeforeEach
    void setUp() {
        when(repository.deleteReadOlderThan(any())).thenReturn(0);
        when(repository.deleteArchivedOlderThan(any())).thenReturn(0);
    }

    @Test
    void purgesExpiredReadAndArchivedNotifications() {
        NotificationRetentionProperties props = new NotificationRetentionProperties(true, 30);
        UserNotificationRetentionJob job = new UserNotificationRetentionJob(repository, props, clock);

        Instant expectedCutoff = now.minus(30, ChronoUnit.DAYS);
        when(repository.deleteReadOlderThan(eq(expectedCutoff))).thenReturn(15);
        when(repository.deleteArchivedOlderThan(eq(expectedCutoff))).thenReturn(5);

        NotificationPurgeResponse response = job.purgeExpiredNotifications();

        assertEquals(20, response.purgedCount());
        assertEquals(expectedCutoff, response.cutoffTimestamp());
        assertEquals(now, response.executedAt());

        verify(repository).deleteReadOlderThan(expectedCutoff);
        verify(repository).deleteArchivedOlderThan(expectedCutoff);
    }

    @Test
    void enforcesMinimumRetentionWindowOfSevenDays() {
        NotificationRetentionProperties props = new NotificationRetentionProperties(true, 2); // less than min
        UserNotificationRetentionJob job = new UserNotificationRetentionJob(repository, props, clock);

        Instant expectedCutoff = now.minus(7, ChronoUnit.DAYS); // capped to 7 days
        when(repository.deleteReadOlderThan(eq(expectedCutoff))).thenReturn(8);
        when(repository.deleteArchivedOlderThan(eq(expectedCutoff))).thenReturn(2);

        NotificationPurgeResponse response = job.purgeExpiredNotifications();

        assertEquals(10, response.purgedCount());
        assertEquals(expectedCutoff, response.cutoffTimestamp());
        verify(repository).deleteReadOlderThan(expectedCutoff);
    }

    @Test
    void doesNotPurgeWhenRetentionDisabled() {
        NotificationRetentionProperties props = new NotificationRetentionProperties(false, 30);
        UserNotificationRetentionJob job = new UserNotificationRetentionJob(repository, props, clock);

        NotificationPurgeResponse response = job.purgeExpiredNotifications();

        assertEquals(0, response.purgedCount());
        verifyNoInteractions(repository);
    }
}
