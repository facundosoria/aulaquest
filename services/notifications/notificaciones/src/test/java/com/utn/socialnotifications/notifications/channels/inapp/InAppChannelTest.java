package com.utn.socialnotifications.notifications.channels.inapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;

import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class InAppChannelTest {

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UserNotificationService service = mock(UserNotificationService.class);
    private final InAppChannel channel = new InAppChannel(repository, service, null);

    @Test
    void truncatesATitleThatFitsTheLegacyColumnButNotTheBell() {
        channel.send(notification("t".repeat(160), "cuerpo", null));

        UserNotification saved = saved();
        assertEquals(UserNotification.TITLE_LENGTH, saved.getTitle().length());
        assertTrue(saved.getTitle().endsWith(TextLimiter.ELLIPSIS));
        assertEquals("cuerpo", saved.getBody());
    }

    @Test
    void truncatesABodyLongerThanTheBellColumn() {
        channel.send(notification("titulo", "b".repeat(600), null));

        UserNotification saved = saved();
        assertEquals("titulo", saved.getTitle());
        assertEquals(UserNotification.BODY_LENGTH, saved.getBody().length());
        assertTrue(saved.getBody().endsWith(TextLimiter.ELLIPSIS));
    }

    @Test
    void storesNullWhenTheMetadataTargetUrlIsUnsafe() {
        String metadata = "{\"target_url\":\"javascript:alert(1)\"}";
        channel.send(notification("titulo", "cuerpo", metadata));

        assertNull(saved().getTargetUrl());
    }

    @Test
    void copiesTheSourceEventTypeIntoTheBellRow() {
        channel.send(notification("titulo", "cuerpo", null));

        assertEquals("RECORDATORIO", saved().getNotificationType());
    }

    @Test
    void keepsTheReadFlagOfTheSourceNotification() {
        Notification source = NotificationFixtures.notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "EXPORT_READY",
                UUID.randomUUID(),
                new NotificationContent("titulo", "cuerpo", null),
                true,
                Instant.now());

        channel.send(source);

        UserNotification saved = saved();
        assertTrue(saved.isRead());
        assertEquals("EXPORT_READY", saved.getNotificationType());
    }

    @Test
        void communityLinkBecomesTheNavigableBellTarget() {
            channel.send(notification("Comentario", "cuerpo", "{\"link\":\"/courses/abc/community/posts/def#comment-123\"}"));
            assertEquals("/courses/abc/community/posts/def#comment-123", saved().getTargetUrl());
        }

        @Test
        void copiesMetadataAsParamsAndSetsSystemTextSource() {
            String metadata = "{\"challenge_id\":\"123\",\"score\":100}";
            channel.send(notification("titulo", "cuerpo", metadata));

            UserNotification saved = saved();
            assertEquals(metadata, saved.getParams());
            assertEquals(UserNotification.TEXT_SOURCE_SYSTEM, saved.getTextSource());
        }

        @Test
        void handlesNullMetadataWithDefaultTextSource() {
            channel.send(notification("titulo", "cuerpo", null));

            UserNotification saved = saved();
            assertNull(saved.getParams());
            assertEquals(UserNotification.TEXT_SOURCE_SYSTEM, saved.getTextSource());
        }

    @Test
    void skipsDeliveryWhenCategoryIsDisabledInPreferences() {
        NotificationPreferenceService preferenceService = mock(NotificationPreferenceService.class);
        InAppChannel channelWithPreferences = new InAppChannel(mock(UserNotificationRepository.class),
                mock(UserNotificationService.class), null, preferenceService);
        Notification notif = notification("titulo", "cuerpo", null);
        when(preferenceService.isCategoryEnabled(notif.getRecipientId(), notif.getEventType())).thenReturn(false);

        channelWithPreferences.send(notif);

        verify(preferenceService).isCategoryEnabled(notif.getRecipientId(), notif.getEventType());
    }

    private UserNotification saved() {
        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        verify(service).publishReceived(any(UserNotification.class));
        return captor.getValue();
    }

    private static Notification notification(final String title, final String body, final String metadata) {
        return NotificationFixtures.notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "RECORDATORIO",
                UUID.randomUUID(),
                new NotificationContent(title, body, metadata),
                false,
                Instant.now());
    }
}
