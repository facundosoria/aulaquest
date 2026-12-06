package com.utn.socialnotifications.notifications.useraccount;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannel;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.dto.UserNotificationDTO;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.notifications.stream.UserNotificationStreamSignal;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserExternalAccountFanOutListenerTest {

    private final UserExternalAccountRepository accountRepository = mock(UserExternalAccountRepository.class);
    private final UserNotificationRepository notificationRepository = mock(UserNotificationRepository.class);
    private final TelegramChannel telegramChannel = mock(TelegramChannel.class);
    private final DiscordChannel discordChannel = mock(DiscordChannel.class);
    private final NotificationPreferenceService preferenceService = mock(NotificationPreferenceService.class);

    private UserExternalAccountFanOutListener listener;
    private final UUID userId = UUID.randomUUID();
    private final UUID notificationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        listener = new UserExternalAccountFanOutListener(
                accountRepository, notificationRepository, telegramChannel, discordChannel);
    }

    @Test
    void dispatchesToTelegramAndDiscordWhenCategoriesMatch() {
        UserExternalAccount account = linkedAccount("ALERTS", "ALERTS");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));
        when(discordChannel.createDm("111111111111111111")).thenReturn(Optional.of("222222222222222222"));

        UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Alumno en riesgo", "Revisá el aula",
                false, Instant.now(), "/target");
        notification.setNotificationType("STUDENT_AT_HIGH_RISK");
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        UserNotificationDTO dto = UserNotificationDTO.from(notification);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, userId, event);

        listener.onNotificationCommitted(signal);

        verify(telegramChannel).sendDirect(
                eq("987654321"),
                argThat(text -> text.contains("[ALERTS]") && text.contains("Alumno en riesgo")));
        verify(discordChannel).createDm("111111111111111111");
        verify(discordChannel).sendToChannel(
                eq("222222222222222222"),
                argThat(text -> text.contains("[ALERTS]") && text.contains("Revisá el aula")));
        assertEquals("222222222222222222", account.getDiscordDmChannelId());
    }

    @Test
    void skipsChannelsWhenCategoryIsNotEnabled() {
        UserExternalAccount account = linkedAccount("ALERTS", "");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Tu nota del parcial", "Cuerpo", false, Instant.now(), "/target");
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        UserNotificationDTO dto = UserNotificationDTO.from(notification);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, userId, event);

        listener.onNotificationCommitted(signal);

        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).createDm(any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void eachChannelFollowsItsOwnCategories() {
        UserExternalAccount account = linkedAccount("CHALLENGES", "ALERTS");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(telegramChannel).sendDirect(eq("987654321"), argThat(text -> text.contains("[CHALLENGES]")));
        verify(discordChannel, never()).createDm(any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void sendsNothingWhenNoCategoryIsSelectedOnEitherChannel() {
        UserExternalAccount account = linkedAccount("", null);
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).createDm(any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void categoriesWithoutALinkedDiscordUserDoNotPublish() {
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setDiscordCategories("CHALLENGES");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(notificationRepository, never()).findById(any());
        verify(discordChannel, never()).createDm(any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void discord403DoesNotUnlinkOrRetry() {
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setDiscordUserId("111111111111111111");
        account.setDiscordCategories("CHALLENGES");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));
        when(discordChannel.createDm("111111111111111111")).thenReturn(Optional.empty());

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(discordChannel, times(1)).createDm("111111111111111111");
        verify(discordChannel, never()).sendToChannel(any(), any());
        verify(accountRepository, never()).delete(any());
        assertEquals("111111111111111111", account.getDiscordUserId());
    }

    @Test
    void discordSend403DoesNotRetryTheSameDelivery() {
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setDiscordUserId("111111111111111111");
        account.setDiscordDmChannelId("222222222222222222");
        account.setDiscordCategories("CHALLENGES");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));
        when(discordChannel.sendToChannel(eq("222222222222222222"), any()))
                .thenReturn(ChannelPost.failed());

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(discordChannel, never()).createDm(any());
        verify(discordChannel, times(1)).sendToChannel(eq("222222222222222222"), any());
        verify(accountRepository, never()).delete(any());
        verify(accountRepository).save(account);
        assertEquals("111111111111111111", account.getDiscordUserId());
        assertNotNull(account.getDiscordDmRefusedAt());
        assertNull(account.getDiscordDmChannelId());
    }

    private UserExternalAccount linkedAccount(final String telegramCategories, final String discordCategories) {
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setTelegramChatId("987654321");
        account.setTelegramCategories(telegramCategories);
        account.setDiscordUserId("111111111111111111");
        account.setDiscordCategories(discordCategories);
        return account;
    }

    private UserNotification challengeNotification() {
        UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Nuevo desafío práctico", "Ya podés resolverlo",
                false, Instant.now(), "/challenges/1");
        notification.setNotificationType("CHALLENGE_PUBLISHED");
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));
        return notification;
    }

    private UserNotificationStreamSignal signalFor(final UserNotification notification) {
        return new UserNotificationStreamSignal(Organizations.ORG_A, userId, new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L,
                UserNotificationDTO.from(notification)));
    }

    @Test
    void palMatrixCanMuteTelegramEvenWhenTheAccountAllowsTheCategory() {
        listener = new UserExternalAccountFanOutListener(
                accountRepository, notificationRepository, telegramChannel, discordChannel, preferenceService);
        when(preferenceService.isChannelEnabled(userId, "DESAFIOS", NotificationChannel.TELEGRAM))
                .thenReturn(false);
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setTelegramChatId("987654321");
        account.setTelegramCategories("CHALLENGES");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        listener.onNotificationCommitted(signalFor(challengeNotification()));

        verify(telegramChannel, never()).sendDirect(any(), any());
    }

    @Test
    void ignoresReadEvents() {
        UserNotificationDTO dto = new UserNotificationDTO(
                notificationId, userId, "Título", "Cuerpo", true, Instant.now(), null);
        NotificationStreamEvent readEvent = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_READ, Instant.now(), 0L, dto);
        listener.onNotificationCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, readEvent));

        NotificationStreamEvent allReadEvent = new NotificationStreamEvent(
                NotificationStreamEventType.ALL_NOTIFICATIONS_READ, Instant.now(), 0L, null);
        listener.onNotificationCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, allReadEvent));

        verify(accountRepository, never()).findById(any());
        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void ignoresWhenUserHasNoActiveExternalChannels() {
        UserExternalAccount emptyAccount = new UserExternalAccount(userId, Instant.now());
        when(accountRepository.findById(userId)).thenReturn(Optional.of(emptyAccount));

        UserNotificationDTO dto = new UserNotificationDTO(
                notificationId, userId, "Título", "Cuerpo", false, Instant.now(), null);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        listener.onNotificationCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, event));

        verify(notificationRepository, never()).findById(any());
        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void usesFallbackInMemoryNotificationWhenNotInRepository() {
        UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setTelegramChatId("987654321");
        account.setTelegramCategories("CHAT");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.empty());

        UserNotificationDTO dto = new UserNotificationDTO(
                notificationId, userId, "Nuevo mensaje", "Revisá el aula", false, Instant.now(), "/chat/room");
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        listener.onNotificationCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, event));

        verify(telegramChannel).sendDirect(
                eq("987654321"),
                argThat(text -> text.contains("[CHAT]") && text.contains("Nuevo mensaje")));
    }

    @Test
    void doesNotThrowWhenExceptionOccursDuringDispatch() {
        when(accountRepository.findById(userId)).thenThrow(new RuntimeException("Simulated DB failure"));

        UserNotificationDTO dto = new UserNotificationDTO(
                notificationId, userId, "Título", "Cuerpo", false, Instant.now(), null);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, userId, event);

        assertDoesNotThrow(() -> listener.onNotificationCommitted(signal));
    }

    @Test
    void skipsSystemNotificationWhenUntypedOrGeneric() {
        UserExternalAccount account = linkedAccount("SYSTEM", "SYSTEM");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Mantenimiento del servidor", "El sistema estará fuera de servicio",
                false, Instant.now(), "/home");
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        UserNotificationDTO dto = UserNotificationDTO.from(notification);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, userId, event);

        listener.onNotificationCommitted(signal);

        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void dispatchesSystemNotificationWhenExplicitlyAllowed() {
        UserExternalAccount account = linkedAccount("SYSTEM", "SYSTEM");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));
        when(discordChannel.createDm("111111111111111111")).thenReturn(Optional.of("222222222222222222"));

        UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Exportación lista", "Tu archivo CSV ya puede descargarse",
                false, Instant.now(), "/exports/1");
        notification.setNotificationType("EXPORT_READY");
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        UserNotificationDTO dto = UserNotificationDTO.from(notification);
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, dto);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, userId, event);

        listener.onNotificationCommitted(signal);

        verify(telegramChannel).sendDirect(
                eq("987654321"),
                argThat(text -> text.contains("[SYSTEM]") && text.contains("Exportación lista")));
        verify(discordChannel).sendToChannel(
                eq("222222222222222222"),
                argThat(text -> text.contains("[SYSTEM]") && text.contains("Tu archivo CSV ya puede descargarse")));
    }

    @Test
    void communityNoticesTravelUnderTheirOwnCategory() {
        listener = new UserExternalAccountFanOutListener(
                accountRepository, notificationRepository, telegramChannel, discordChannel, preferenceService);
        when(preferenceService.isChannelEnabled(eq(userId), eq("COMUNIDAD"), any())).thenReturn(true);
        when(accountRepository.findById(userId)).thenReturn(Optional.of(linkedAccount("COMMUNITY", "COMMUNITY")));
        when(discordChannel.createDm("111111111111111111")).thenReturn(Optional.of("222222222222222222"));

        listener.onNotificationCommitted(signalFor(communityNotification("COMMUNITY_ANSWER_RECEIVED")));

        verify(telegramChannel).sendDirect(eq("987654321"), argThat(text -> text.contains("[COMMUNITY]")));
        verify(discordChannel).sendToChannel(eq("222222222222222222"), argThat(text -> text.contains("[COMMUNITY]")));
        verify(preferenceService).isChannelEnabled(userId, "COMUNIDAD", NotificationChannel.TELEGRAM);
    }

    @Test
    void aSystemSubscriptionNoLongerCarriesCommunityNotices() {
        when(accountRepository.findById(userId)).thenReturn(Optional.of(linkedAccount("SYSTEM", "SYSTEM")));

        listener.onNotificationCommitted(signalFor(communityNotification("COMMUNITY_COMMENT_RECEIVED")));

        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void communityTypesOutsideTheAllowlistStayInTheBell() {
        when(accountRepository.findById(userId)).thenReturn(Optional.of(linkedAccount("COMMUNITY", "COMMUNITY")));

        listener.onNotificationCommitted(signalFor(communityNotification("COMMUNITY_REPORTS_PENDING_REMINDER")));

        verify(telegramChannel, never()).sendDirect(any(), any());
        verify(discordChannel, never()).sendToChannel(any(), any());
    }

    @Test
    void thePalMatrixCanMuteCommunityOnTelegram() {
        listener = new UserExternalAccountFanOutListener(
                accountRepository, notificationRepository, telegramChannel, discordChannel, preferenceService);
        when(preferenceService.isChannelEnabled(userId, "COMUNIDAD", NotificationChannel.TELEGRAM)).thenReturn(false);
        final UserExternalAccount account = new UserExternalAccount(userId, Instant.now());
        account.setTelegramChatId("987654321");
        account.setTelegramCategories("COMMUNITY");
        when(accountRepository.findById(userId)).thenReturn(Optional.of(account));

        listener.onNotificationCommitted(signalFor(communityNotification("COMMUNITY_ANSWER_ACCEPTED")));

        verify(telegramChannel, never()).sendDirect(any(), any());
    }

    private UserNotification communityNotification(final String type) {
        final UserNotification notification = NotificationFixtures.userNotification(
                notificationId, userId, "Nueva respuesta", "Respondieron tu pregunta",
                false, Instant.now(), "/community/questions/1");
        notification.setNotificationType(type);
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));
        return notification;
    }

    @Test
    void aChatMessageOffTheBellStillReachesTelegram() {
        when(accountRepository.findById(userId)).thenReturn(Optional.of(linkedAccount("CHAT", "")));
        UserNotification message = NotificationFixtures.userNotification(
                notificationId, userId, "Ana te escribió", "", false, Instant.now(), "/chat/r");
        message.setNotificationType(UserNotification.CHAT_MESSAGE_TYPE);
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(message));
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 0L, UserNotificationDTO.from(message));

        listener.onNotificationCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, event, false));

        verify(telegramChannel).sendDirect(eq("987654321"), argThat(text -> text.contains("[CHAT]")));
    }
}
