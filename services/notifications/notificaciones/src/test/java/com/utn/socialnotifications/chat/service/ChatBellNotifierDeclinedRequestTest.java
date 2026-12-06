package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class ChatBellNotifierDeclinedRequestTest {

    private final UUID requester = UUID.randomUUID();
    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UserNotificationService service = mock(UserNotificationService.class);
    private final NotificationPreferenceService preferences = mock(NotificationPreferenceService.class);
    private final ChatBellNotifier notifier = new ChatBellNotifier(mock(ChatChannelMemberRepository.class), repository,
            service, new HtmlSanitizer(), mock(PlatformTransactionManager.class), preferences);

    @Test
    void theRequesterGetsARowNamingWhoDeclinedAndItIsPushed() {
        when(preferences.isCategoryEnabled(requester, ChatBellNotifier.MESSAGE_REQUEST_DECLINED_TYPE)).thenReturn(true);

        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, requester, "  Bruno Paz ");

        final UserNotification saved = saved();
        assertEquals("Bruno Paz rechazó tu solicitud", saved.getTitle());
        assertEquals(ChatBellNotifier.MESSAGE_REQUEST_DECLINED_BODY, saved.getBody());
        assertEquals("CHAT_MESSAGE_REQUEST_DECLINED", saved.getNotificationType());
        assertEquals("/chat", saved.getTargetUrl());
        assertEquals(requester, saved.getUserId());
        assertEquals(Organizations.ORG_A, saved.getOrganizationId());
        verify(service).publishReceived(saved);
    }

    @Test
    void aNameUsersCannotGiveSaysAlguien() {
        when(preferences.isCategoryEnabled(requester, ChatBellNotifier.MESSAGE_REQUEST_DECLINED_TYPE)).thenReturn(true);

        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, requester, null);

        assertEquals("Alguien rechazó tu solicitud", saved().getTitle());
    }

    @Test
    void aDisabledPreferenceTellsNobody() {
        when(preferences.isCategoryEnabled(requester, ChatBellNotifier.MESSAGE_REQUEST_DECLINED_TYPE)).thenReturn(false);

        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, requester, "Bruno");

        verifyNoInteractions(repository, service);
    }

    @Test
    void noRequesterTellsNobody() {
        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, null, "Bruno");

        verifyNoInteractions(repository, service);
    }

    @Test
    void aFailedPushKeepsTheRowAndDoesNotReachTheCaller() {
        when(preferences.isCategoryEnabled(requester, ChatBellNotifier.MESSAGE_REQUEST_DECLINED_TYPE)).thenReturn(true);
        doThrow(new IllegalStateException("redis down")).when(service).publishReceived(any(UserNotification.class));

        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, requester, "Bruno");

        saved();
        verify(service).publishReceived(any(UserNotification.class));
    }

    @Test
    void aFailedStoreIsLoggedAndNothingIsPushed() {
        when(preferences.isCategoryEnabled(requester, ChatBellNotifier.MESSAGE_REQUEST_DECLINED_TYPE)).thenReturn(true);
        doThrow(new IllegalStateException("db down")).when(repository).save(any(UserNotification.class));

        notifier.notifyMessageRequestDeclined(Organizations.ORG_A, requester, "Bruno");

        verifyNoInteractions(service);
    }

    private UserNotification saved() {
        final ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
