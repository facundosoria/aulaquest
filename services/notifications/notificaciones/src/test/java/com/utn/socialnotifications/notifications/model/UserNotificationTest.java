package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserNotificationTest {

    private final UUID id = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final Instant createdAt = Instant.now();

    @Test
    void exposesConstructorValues() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false, createdAt, "/target");

        assertEquals(id, notification.getId());
        assertEquals(userId, notification.getUserId());
        assertEquals("Title", notification.getTitle());
        assertEquals("Body", notification.getBody());
        assertFalse(notification.isRead());
        assertEquals(createdAt, notification.getCreatedAt());
        assertEquals("/target", notification.getTargetUrl());
    }

    @Test
    void targetUrlIsOptional() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false, createdAt, null);

        assertNull(notification.getTargetUrl());
    }

    @Test
    void createsUnreadChatMessageNotification() {
        UserNotification notification = UserNotification.forChatMessageScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "Nuevo mensaje", "Hola",
                "/chat/room", createdAt, UserNotification.CHAT_MESSAGE_TYPE);

        assertEquals(id, notification.getId());
        assertEquals(userId, notification.getUserId());
        assertFalse(notification.isRead());
        assertEquals("/chat/room", notification.getTargetUrl());
        assertEquals(UserNotification.CHAT_MESSAGE_TYPE, notification.getNotificationType());
    }

    @Test
    void chatNotificationKeepsAnExplicitType() {
        UserNotification notification = UserNotification.forChatMessageScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "chat:appeals:x", "Apelación",
                "/chat/courses/c/appeals", createdAt, "CHAT_APPEAL_OPENED");

        assertEquals("CHAT_APPEAL_OPENED", notification.getNotificationType());
    }

    @Test
    void eventNotificationStoresTheEventTypeUnread() {
        UserNotification notification = UserNotification.forEventScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "Title", "Body", "/target",
                createdAt, "EXPORT_READY");

        assertEquals("EXPORT_READY", notification.getNotificationType());
        assertFalse(notification.isRead());
        assertEquals("/target", notification.getTargetUrl());
    }

    @Test
    void eventNotificationDropsABlankType() {
        UserNotification notification = UserNotification.forEventScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "Title", "Body", null,
                createdAt, "  ");

        assertNull(notification.getNotificationType());
    }

    @Test
    void eventNotificationDropsATypeLongerThanTheColumn() {
        String tooLong = "T".repeat(UserNotification.NOTIFICATION_TYPE_LENGTH + 1);

        UserNotification notification = UserNotification.forEventScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "Title", "Body", null,
                createdAt, tooLong);

        assertNull(notification.getNotificationType());
    }

    @Test
    void challengePublishNotificationIsTypedAsChallengePublished() {
        UserNotification notification = UserNotification.forChallengePublishScoped(id, new NotificationOwner(userId, Organizations.ORG_A), "Title", "Body",
                "/desafios/1", createdAt,
                new UserNotification.ChallengePublishContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertEquals(UserNotification.CHALLENGE_PUBLISHED_TYPE, notification.getNotificationType());
    }

    @Test
    void legacyConstructorLeavesTheTypeEmpty() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false, createdAt, null);

        assertNull(notification.getNotificationType());
    }

    @Test
    void rejectsNullId() {
        assertThrows(NullPointerException.class,
                () -> NotificationFixtures.userNotification(null, userId, "Title", "Body", false, createdAt, null));
    }

    @Test
    void rejectsNullUserId() {
        assertThrows(NullPointerException.class,
                () -> NotificationFixtures.userNotification(id, null, "Title", "Body", false, createdAt, null));
    }

    @Test
    void rejectsNullTitle() {
        assertThrows(NullPointerException.class,
                () -> NotificationFixtures.userNotification(id, userId, null, "Body", false, createdAt, null));
    }

    @Test
    void rejectsNullBody() {
        assertThrows(NullPointerException.class,
                () -> NotificationFixtures.userNotification(id, userId, "Title", null, false, createdAt, null));
    }

    @Test
    void rejectsNullCreatedAt() {
        assertThrows(NullPointerException.class,
                () -> NotificationFixtures.userNotification(id, userId, "Title", "Body", false, null, null));
    }

    @Test
    void markAsReadFlipsUnreadToReadAndReturnsTrue() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false, createdAt, null);

        boolean flipped = notification.markAsRead();

        assertTrue(flipped);
        assertTrue(notification.isRead());
    }

    @Test
    void markAsReadIsIdempotentOnceAlreadyRead() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", true, createdAt, null);

        boolean flipped = notification.markAsRead();

        assertFalse(flipped);
        assertTrue(notification.isRead());
    }

    @Test
    void assignsAndExposesLocalizationParamsAndTextSource() {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false, createdAt, null);
        assertNull(notification.getParams());
        assertEquals("SYSTEM", notification.getTextSource());

        notification.withLocalization("{\"author_name\":\"Profesor\",\"group\":true}", "SYSTEM");
        assertEquals("{\"author_name\":\"Profesor\",\"group\":true}", notification.getParams());
        assertEquals("SYSTEM", notification.getTextSource());

        notification.setParams("{\"key\":\"val\"}");
        notification.setTextSource("CUSTOM");
        assertEquals("{\"key\":\"val\"}", notification.getParams());
        assertEquals("CUSTOM", notification.getTextSource());
    }

    @Test
    void protectedConstructorExistsForJpa() {
        UserNotification notification = new UserNotification();

        assertNull(notification.getId());
    }

    @Test
    void chatMessagesAndMentionsStayOutOfTheBell() {
        assertFalse(typed(UserNotification.CHAT_MESSAGE_TYPE).isShownInBell());
        assertFalse(typed(UserNotification.CHAT_MENTION_TYPE).isShownInBell());
    }

    @Test
    void requestsInvitationsAndUntypedRowsStayInTheBell() {
        assertTrue(typed("CHAT_MESSAGE_REQUEST").isShownInBell());
        assertTrue(typed("CHAT_MESSAGE_REQUEST_DECLINED").isShownInBell());
        assertTrue(typed("CHAT_GROUP_INVITATION").isShownInBell());
        assertTrue(typed(null).isShownInBell());
    }

    @Test
    void theBellQueriesLeaveOutTheSameTypes() {
        String clause = UserNotificationRepository.BELL_ROW;
        UserNotification.CHAT_ONLY_TYPES.forEach(type -> assertTrue(clause.contains("'" + type + "'"), type));
        assertEquals(UserNotification.CHAT_ONLY_TYPES.size() * 2, clause.chars().filter(c -> c == '\'').count());
    }

    private UserNotification typed(final String type) {
        UserNotification notification = NotificationFixtures.userNotification(id, userId, "Title", "Body", false,
                createdAt, "/target");
        notification.setNotificationType(type);
        return notification;
    }

    @Test
    void updateContentRewritesTextAndSearchWithoutChangingTheReadFlag() {
        UserNotification notice = UserNotification.forReference(UUID.randomUUID(),
                new NotificationOwner(UUID.randomUUID(), UUID.randomUUID()),
                new UserNotification.ReferencedContent("Titulo viejo", "Cuerpo viejo", "/a"), Instant.now(),
                new UserNotification.ReferenceSource("EVALUATION_REVIEW_PENDING", "k", UUID.randomUUID()));

        notice.updateContent("Notas nuevas", "Tenés 2 notas");

        assertEquals("Notas nuevas", notice.getTitle());
        assertEquals("Tenés 2 notas", notice.getBody());
        assertEquals("/a", notice.getTargetUrl());
        assertFalse(notice.isRead());
        assertTrue(notice.getSearchText().contains("tenes 2 notas"));
        assertThrows(NullPointerException.class, () -> notice.updateContent(null, "x"));
        assertThrows(NullPointerException.class, () -> notice.updateContent("x", null));
    }
}
