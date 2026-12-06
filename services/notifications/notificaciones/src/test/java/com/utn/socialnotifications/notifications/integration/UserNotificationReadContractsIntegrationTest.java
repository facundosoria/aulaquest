package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserNotificationReadContractsIntegrationTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    /** A chat notice the bell keeps: the chat button does not count requests. */
    private static final String MESSAGE_REQUEST_TYPE = "CHAT_MESSAGE_REQUEST";

    @Autowired
    private UserNotificationRepository repository;

    @Test
    void chatMessagesAndMentionsStayOutOfTheBellButCanStillBeMarkedRead() throws Exception {
        UUID userId = UUID.randomUUID();
        UserNotification message = saveChatNotification(userId, false, Organizations.ORG_A,
                UserNotification.CHAT_MESSAGE_TYPE);
        UserNotification mention = saveChatNotification(userId, false, Organizations.ORG_A,
                UserNotification.CHAT_MENTION_TYPE);
        UserNotification request = saveChatNotification(userId, false);

        HttpResponse<String> count = send("GET", "/api/notifications/unread-count", userId);
        assertEquals(200, count.statusCode(), count.body());
        assertTrue(count.body().contains("\"count\":1"), count.body());

        HttpResponse<String> mailbox = send("GET", "/api/notifications", userId);
        assertEquals(200, mailbox.statusCode(), mailbox.body());
        assertTrue(mailbox.body().contains(request.getId().toString()), mailbox.body());
        assertFalse(mailbox.body().contains(message.getId().toString()), mailbox.body());
        assertFalse(mailbox.body().contains(mention.getId().toString()), mailbox.body());

        HttpResponse<String> unreadOnly = send("GET", "/api/notifications?unreadOnly=true", userId);
        assertFalse(unreadOnly.body().contains(message.getId().toString()), unreadOnly.body());

        HttpResponse<String> read = send("PATCH", "/api/notifications/" + message.getId() + "/read", userId);
        assertEquals(204, read.statusCode(), read.body());
        HttpResponse<String> after = send("GET", "/api/notifications/unread-count", userId);
        assertTrue(after.body().contains("\"count\":1"), after.body());
    }

    @Test
    void unreadCountIncludesMessageRequestsAndMarkReadIsIdempotentAndOwned() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UserNotification direct = saveChatNotification(userId, false);
        saveChatNotification(userId, false);
        saveChatNotification(userId, true);
        saveChatNotification(otherUserId, false);

        HttpResponse<String> count = send("GET", "/api/notifications/unread-count", userId);
        assertEquals(200, count.statusCode(), count.body());
        assertTrue(count.body().contains("\"count\":2"), count.body());

        HttpResponse<String> read = send("PATCH", "/api/notifications/" + direct.getId() + "/read", userId);
        assertEquals(204, read.statusCode(), read.body());
        assertTrue(repository.findByIdAndUserId(direct.getId(), userId).orElseThrow().isRead());

        HttpResponse<String> repeat = send("PATCH", "/api/notifications/" + direct.getId() + "/read", userId);
        assertEquals(204, repeat.statusCode(), repeat.body());

        HttpResponse<String> stranger = send("PATCH", "/api/notifications/" + direct.getId() + "/read", otherUserId);
        assertEquals(404, stranger.statusCode(), stranger.body());
        assertEquals(1L, repository.countByUserIdAndIsReadFalse(userId));
    }

    @Test
    void mailboxAndReadMarksAreScopedToTheRequestedOrganization() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        UserNotification notificationA = saveChatNotification(userId, false, organizationA);
        UserNotification notificationB = saveChatNotification(userId, false, organizationB);

        HttpResponse<String> countA = send("GET", "/api/notifications/unread-count", userId, organizationA);
        assertEquals(200, countA.statusCode(), countA.body());
        assertTrue(countA.body().contains("\"count\":1"), countA.body());

        HttpResponse<String> mailboxA = send("GET", "/api/notifications", userId, organizationA);
        assertEquals(200, mailboxA.statusCode(), mailboxA.body());
        assertTrue(mailboxA.body().contains(notificationA.getId().toString()), mailboxA.body());
        assertFalse(mailboxA.body().contains(notificationB.getId().toString()), mailboxA.body());

        HttpResponse<String> crossOrganizationRead = send("PATCH",
                "/api/notifications/" + notificationB.getId() + "/read", userId, organizationA);
        assertEquals(404, crossOrganizationRead.statusCode(), crossOrganizationRead.body());
        HttpResponse<String> ownRead = send("PATCH",
                "/api/notifications/" + notificationA.getId() + "/read", userId, organizationA);
        assertEquals(204, ownRead.statusCode(), ownRead.body());
        assertEquals(1L, repository.countByUserIdAndOrganizationIdAndIsReadFalse(userId, organizationB));
    }

    private UserNotification saveChatNotification(final UUID userId, final boolean read) {
        return saveChatNotification(userId, read, Organizations.ORG_A);
    }

    private UserNotification saveChatNotification(final UUID userId, final boolean read,
                                                  final UUID organizationId) {
        return saveChatNotification(userId, read, organizationId, MESSAGE_REQUEST_TYPE);
    }

    private UserNotification saveChatNotification(final UUID userId, final boolean read,
                                                  final UUID organizationId, final String type) {
        UserNotification notification = UserNotification.forChatMessageScoped(
                UUID.randomUUID(),
                new NotificationOwner(userId, organizationId),
                "Nuevo mensaje",
                "Hola",
                "/chat/" + UUID.randomUUID(),
                Instant.now(),
                type
        );
        if (read) {
            notification.markAsRead();
        }
        UserNotification saved = repository.saveAndFlush(notification);
        assertFalse(saved.getTitle().isBlank());
        return saved;
    }

    private HttpResponse<String> send(final String method, final String path, final UUID userId)
            throws IOException, InterruptedException {
        return send(method, path, userId, Organizations.ORG_A);
    }

    private HttpResponse<String> send(final String method, final String path, final UUID userId,
                                      final UUID organizationId) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, "USER")
                .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
