package com.utn.socialnotifications.notifications.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.UserNotification;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

/**
 * Proves, against a real (H2) persistence context, that the bell repository strictly scopes
 * every query to the owning user: {@code userA} can never see or count {@code userB}'s rows, even
 * though both share the same table.
 */
@DataJpaTest
class UserNotificationRepositoryTest {

    @Autowired
    private UserNotificationRepository repository;

    private final UUID userA = UUID.randomUUID();
    private final UUID userB = UUID.randomUUID();

    private UserNotification notificationFor(final UUID ownerId, final String title, final boolean read,
                                              final Instant createdAt) {
        return NotificationFixtures.userNotification(UUID.randomUUID(), ownerId, title, "Body", read, createdAt, null);
    }

    @Test
    void countByUserIdAndIsReadFalseIsolatesUnreadCountsBetweenUsers() {
        repository.saveAndFlush(notificationFor(userA, "A unread 1", false, Instant.parse("2026-09-01T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userA, "A unread 2", false, Instant.parse("2026-09-02T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userA, "A read", true, Instant.parse("2026-09-03T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userB, "B unread", false, Instant.parse("2026-09-01T10:00:00Z")));

        assertEquals(2L, repository.countByUserIdAndIsReadFalse(userA));
        assertEquals(1L, repository.countByUserIdAndIsReadFalse(userB));
    }

    @Test
    void findByUserIdOrderByCreatedAtDescReturnsOnlyThatUsersRowsNewestFirst() {
        repository.saveAndFlush(notificationFor(userA, "A oldest", false, Instant.parse("2026-09-01T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userA, "A newest", false, Instant.parse("2026-09-03T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userA, "A middle", false, Instant.parse("2026-09-02T10:00:00Z")));
        repository.saveAndFlush(notificationFor(userB, "B only", false, Instant.parse("2026-09-05T10:00:00Z")));

        Page<UserNotification> page = repository.findByUserIdOrderByCreatedAtDesc(userA, PageRequest.of(0, 20));

        assertEquals(3L, page.getTotalElements());
        assertEquals(
                List.of("A newest", "A middle", "A oldest"),
                page.getContent().stream().map(UserNotification::getTitle).toList());
        assertTrue(page.getContent().stream().allMatch(notification -> notification.getUserId().equals(userA)));
    }

    @Test
    void findByIdAndUserIdDoesNotLeakAnotherUsersNotification() {
        UserNotification notification = repository.saveAndFlush(
                notificationFor(userA, "A only", false, Instant.parse("2026-09-01T10:00:00Z")));

        Optional<UserNotification> asOwner = repository.findByIdAndUserId(notification.getId(), userA);
        Optional<UserNotification> asStranger = repository.findByIdAndUserId(notification.getId(), userB);

        assertTrue(asOwner.isPresent());
        assertTrue(asStranger.isEmpty());
    }

    @Test
    void markAllAsReadByUserIdOnlyFlipsTheCallingUsersRows() {
        UserNotification userANotification = repository.saveAndFlush(
                notificationFor(userA, "A unread", false, Instant.parse("2026-09-01T10:00:00Z")));
        UserNotification userBNotification = repository.saveAndFlush(
                notificationFor(userB, "B unread", false, Instant.parse("2026-09-01T10:00:00Z")));

        repository.markAllAsReadByUserId(userA);

        assertTrue(repository.findByIdAndUserId(userANotification.getId(), userA).orElseThrow().isRead());
        assertFalse(repository.findByIdAndUserId(userBNotification.getId(), userB).orElseThrow().isRead());
        assertEquals(0L, repository.countByUserIdAndIsReadFalse(userA));
        assertEquals(1L, repository.countByUserIdAndIsReadFalse(userB));
    }
}
