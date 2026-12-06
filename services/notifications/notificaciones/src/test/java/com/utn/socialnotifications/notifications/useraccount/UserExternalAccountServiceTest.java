package com.utn.socialnotifications.notifications.useraccount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.discord.DiscordBotProperties;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.externalgroup.TelegramBindCodeResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class UserExternalAccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-16T21:00:00Z");

    private final UserExternalAccountRepository accounts = mock(UserExternalAccountRepository.class);
    private final UserExternalBindCodeRepository bindCodes = mock(UserExternalBindCodeRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneId.of("UTC"));

    private UserExternalAccountService service;
    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new UserExternalAccountService(accounts, bindCodes, "frctup_bot", clock);
        userId = UUID.randomUUID();
    }

    @Test
    void issueBindCodeInvalidatesPreviousCodesAndPersistsNewOne() {
        UserExternalBindCode prevCode = new UserExternalBindCode(
                UUID.randomUUID(), userId, "oldhash", NOW.plusSeconds(300));
        when(bindCodes.findByUserIdAndUsedAtIsNull(userId)).thenReturn(List.of(prevCode));
        when(bindCodes.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TelegramBindCodeResponse response = service.issueBindCode(userId);

        assertNotNull(prevCode.getUsedAt());
        assertTrue(response.deepLink().startsWith("https://t.me/frctup_bot?start="));
        assertEquals(NOW.plus(UserExternalAccountService.CODE_TTL), response.expiresAt());

        ArgumentCaptor<UserExternalBindCode> captor = ArgumentCaptor.forClass(UserExternalBindCode.class);
        verify(bindCodes).save(captor.capture());
        UserExternalBindCode saved = captor.getValue();
        assertEquals(userId, saved.getUserId());
        assertNull(saved.getUsedAt());
    }

    @Test
    void confirmPersonalBindBindsAccountAndInitializesDefaultCategories() {
        String rawToken = "mySecretToken1234567890abcdef";
        String hash = UserExternalAccountService.hash(rawToken);
        UserExternalBindCode code = new UserExternalBindCode(
                UUID.randomUUID(), userId, hash, NOW.plusSeconds(600));
        when(bindCodes.findByCodeHash(hash)).thenReturn(Optional.of(code));
        when(accounts.findByTelegramChatId("987654321")).thenReturn(Optional.empty());
        when(accounts.findById(userId)).thenReturn(Optional.empty());
        when(accounts.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PersonalBindOutcome outcome = service.confirmPersonalBind(rawToken, "987654321");

        assertEquals(PersonalBindOutcome.LINKED, outcome);
        assertNotNull(code.getUsedAt());

        ArgumentCaptor<UserExternalAccount> captor = ArgumentCaptor.forClass(UserExternalAccount.class);
        verify(accounts).save(captor.capture());
        UserExternalAccount savedAccount = captor.getValue();
        assertEquals(userId, savedAccount.getUserId());
        assertEquals("987654321", savedAccount.getTelegramChatId());
        assertEquals(UserExternalAccountService.DEFAULT_TELEGRAM_CATEGORIES, savedAccount.getTelegramCategories());
    }

    @Test
    void confirmPersonalBindRefusesATelegramThatBelongsToAnotherUser() {
        String rawToken = "mySecretToken1234567890abcdef";
        String hash = UserExternalAccountService.hash(rawToken);
        UserExternalBindCode code = new UserExternalBindCode(
                UUID.randomUUID(), userId, hash, NOW.plusSeconds(600));
        when(bindCodes.findByCodeHash(hash)).thenReturn(Optional.of(code));

        UUID oldUserId = UUID.randomUUID();
        UserExternalAccount oldAccount = new UserExternalAccount(oldUserId, NOW.minusSeconds(1000));
        oldAccount.setTelegramChatId("987654321");
        when(accounts.findByTelegramChatId("987654321")).thenReturn(Optional.of(oldAccount));
        when(accounts.findById(userId)).thenReturn(Optional.empty());

        PersonalBindOutcome result = service.confirmPersonalBind(rawToken, "987654321");

        assertEquals(PersonalBindOutcome.TELEGRAM_IN_USE, result);
        assertEquals("987654321", oldAccount.getTelegramChatId());
        assertNull(code.getUsedAt());
        verify(accounts, never()).save(any());
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void confirmPersonalBindLetsTheSameUserLinkTheSameTelegramAgain() {
        String rawToken = "mySecretToken1234567890abcdef";
        String hash = UserExternalAccountService.hash(rawToken);
        UserExternalBindCode code = new UserExternalBindCode(
                UUID.randomUUID(), userId, hash, NOW.plusSeconds(600));
        when(bindCodes.findByCodeHash(hash)).thenReturn(Optional.of(code));
        UserExternalAccount own = new UserExternalAccount(userId, NOW.minusSeconds(1000));
        own.setTelegramChatId("987654321");
        when(accounts.findByTelegramChatId("987654321")).thenReturn(Optional.of(own));
        when(accounts.findById(userId)).thenReturn(Optional.of(own));
        when(accounts.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(PersonalBindOutcome.LINKED, service.confirmPersonalBind(rawToken, "987654321"));
    }

    @Test
    void confirmPersonalBindRejectsExpiredOrUsedCode() {
        String rawToken = "token";
        String hash = UserExternalAccountService.hash(rawToken);
        UserExternalBindCode expired = new UserExternalBindCode(
                UUID.randomUUID(), userId, hash, NOW.minusSeconds(10));
        when(bindCodes.findByCodeHash(hash)).thenReturn(Optional.of(expired));

        PersonalBindOutcome result = service.confirmPersonalBind(rawToken, "987654321");

        assertEquals(PersonalBindOutcome.INVALID_CODE, result);
        verify(accounts, never()).save(any());
    }

    @Test
    void confirmPersonalBindRejectsGroupOrInvalidChatIds() {
        assertEquals(PersonalBindOutcome.IGNORED, service.confirmPersonalBind("token", null));
        assertEquals(PersonalBindOutcome.IGNORED, service.confirmPersonalBind("token", "-100200300"));
        assertEquals(PersonalBindOutcome.IGNORED, service.confirmPersonalBind("token", "not-a-number"));
    }

    @Test
    void updatePreferencesSavesCategoriesWithoutLinkingDiscord() {
        when(accounts.findById(userId)).thenReturn(Optional.empty());
        when(accounts.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateUserExternalPreferencesRequest request = new UpdateUserExternalPreferencesRequest(
                Set.of("GRADES", "ALERTS"),
                Set.of("CHAT")
        );

        UserExternalAccountView view = service.updatePreferences(userId, request);

        assertFalse(view.discordLinked());
        assertEquals(Set.of("ALERTS", "GRADES"), view.telegramCategories());
        assertEquals(Set.of("CHAT"), view.discordCategories());
        ArgumentCaptor<UserExternalAccount> captor = ArgumentCaptor.forClass(UserExternalAccount.class);
        verify(accounts).save(captor.capture());
        assertNull(captor.getValue().getDiscordUserId());
    }

    @Test
    void unlinkTelegramDeletesAccountWhenNoDiscordLinked() {
        UserExternalAccount account = new UserExternalAccount(userId, NOW);
        account.setTelegramChatId("123456");
        account.setTelegramCategories("GRADES,ALERTS");
        when(accounts.findById(userId)).thenReturn(Optional.of(account));

        service.unlinkTelegram(userId);

        assertNull(account.getTelegramChatId());
        assertNull(account.getTelegramCategories());
        verify(accounts).delete(account);
        verify(accounts, never()).save(any());
    }

    @Test
    void unlinkTelegramPreservesDiscordWhenBothPresent() {
        UserExternalAccount account = new UserExternalAccount(userId, NOW);
        account.setTelegramChatId("123456");
        account.setTelegramCategories("GRADES,ALERTS");
        account.setDiscordUserId("111111111111111111");
        account.setDiscordCategories("GRADES");
        when(accounts.findById(userId)).thenReturn(Optional.of(account));

        service.unlinkTelegram(userId);

        assertNull(account.getTelegramChatId());
        assertNull(account.getTelegramCategories());
        assertEquals("111111111111111111", account.getDiscordUserId());
        assertEquals("GRADES", account.getDiscordCategories());
        verify(accounts).save(account);
        verify(accounts, never()).delete(any());
    }

    @Test
    void unlinkDiscordDeletesAccountWhenNoTelegramLinked() {
        UserExternalAccount account = new UserExternalAccount(userId, NOW);
        account.setDiscordUserId("111111111111111111");
        account.setDiscordDmChannelId("222222222222222222");
        account.setDiscordCategories("GRADES");
        when(accounts.findById(userId)).thenReturn(Optional.of(account));

        service.unlinkDiscord(userId);

        assertNull(account.getDiscordUserId());
        assertNull(account.getDiscordDmChannelId());
        assertNull(account.getDiscordCategories());
        verify(accounts).delete(account);
        verify(accounts, never()).save(any());
    }

    @Test
    void unlinkDiscordPreservesTelegramWhenBothPresent() {
        UserExternalAccount account = new UserExternalAccount(userId, NOW);
        account.setTelegramChatId("123456");
        account.setTelegramCategories("GRADES,ALERTS");
        account.setDiscordUserId("111111111111111111");
        account.setDiscordDmChannelId("222222222222222222");
        account.setDiscordCategories("GRADES");
        when(accounts.findById(userId)).thenReturn(Optional.of(account));

        service.unlinkDiscord(userId);

        assertNull(account.getDiscordUserId());
        assertNull(account.getDiscordDmChannelId());
        assertNull(account.getDiscordCategories());
        assertEquals("123456", account.getTelegramChatId());
        assertEquals("GRADES,ALERTS", account.getTelegramCategories());
        verify(accounts).save(account);
        verify(accounts, never()).delete(any());
    }

    @Test
    void confirmPersonalBindPreservesExistingDiscordConfig() {
        String rawToken = "myDiscordToken1234567890abcdef";
        String hash = UserExternalAccountService.hash(rawToken);
        UserExternalBindCode code = new UserExternalBindCode(
                UUID.randomUUID(), userId, hash, NOW.plusSeconds(600));
        when(bindCodes.findByCodeHash(hash)).thenReturn(Optional.of(code));

        UserExternalAccount existingAccount = new UserExternalAccount(userId, NOW.minusSeconds(500));
        existingAccount.setDiscordUserId("111111111111111111");
        existingAccount.setDiscordCategories("ACADEMIC");
        when(accounts.findByTelegramChatId("987654321")).thenReturn(Optional.empty());
        when(accounts.findById(userId)).thenReturn(Optional.of(existingAccount));
        when(accounts.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PersonalBindOutcome result = service.confirmPersonalBind(rawToken, "987654321");

        assertEquals(PersonalBindOutcome.LINKED, result);
        assertEquals("987654321", existingAccount.getTelegramChatId());
        assertEquals("111111111111111111", existingAccount.getDiscordUserId());
        assertEquals("ACADEMIC", existingAccount.getDiscordCategories());
        verify(accounts).save(existingAccount);
    }

    @Test
    void getViewLinksDiscordByUserIdOnly() {
        UserExternalAccount account = new UserExternalAccount(userId, NOW);
        account.setTelegramChatId("123456789");
        account.setTelegramCategories("GRADES,CHAT");
        when(accounts.findById(userId)).thenReturn(Optional.of(account));

        UserExternalAccountView view = service.getView(userId);

        assertTrue(view.telegramLinked());
        assertEquals("*****6789", view.telegramChatIdMasked());
        assertFalse(view.discordLinked());
        assertTrue(view.availableCategories().contains("GRADES"));
        assertTrue(view.availableCategories().contains("CHALLENGES"));
        assertEquals(Set.of("CHAT", "GRADES"), view.telegramCategories());
    }

    @Test
    void issueDiscordOAuthRequiresConfiguration() {
        assertThrows(ApiException.class, () -> service.issueDiscordOAuth(userId));
    }

    @Test
    void issueDiscordOAuthReturnsAuthorizeUrlAndInvalidatesPreviousState() {
        UserDiscordOauthRepository oauth = mock(UserDiscordOauthRepository.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        UserDiscordOauth previous = new UserDiscordOauth(
                UUID.randomUUID(), userId, "oldhash", NOW.plusSeconds(300));
        when(oauth.findByUserIdAndUsedAtIsNull(userId)).thenReturn(List.of(previous));
        when(oauth.save(any())).thenAnswer(inv -> inv.getArgument(0));
        UserExternalAccountService oauthService = new UserExternalAccountService(
                accounts, bindCodes, "frctup_bot",
                new UserExternalAccountService.DiscordUserOAuthDeps(
                        oauth, discord,
                        new DiscordBotProperties("app-id", "https://bot.example/callback",
                                "https://app.example/discord/user")),
                clock);

        DiscordUserOAuthResponse response = oauthService.issueDiscordOAuth(userId);

        assertNotNull(previous.getUsedAt());
        assertTrue(response.authorizeUrl().startsWith("https://discord.com/oauth2/authorize?client_id=app-id"));
        assertTrue(response.authorizeUrl().contains("scope=identify"));
        assertTrue(response.authorizeUrl().contains("redirect_uri="));
        assertEquals(NOW.plus(UserExternalAccountService.CODE_TTL), response.expiresAt());
        verify(oauth).save(any(UserDiscordOauth.class));
    }

    @Test
    void confirmDiscordOAuthStoresUserIdAndDefaultCategories() {
        UserDiscordOauthRepository oauth = mock(UserDiscordOauthRepository.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        String rawState = "state-token";
        UserDiscordOauth row = new UserDiscordOauth(
                UUID.randomUUID(), userId, UserExternalAccountService.hash(rawState), NOW.plusSeconds(600));
        when(oauth.findByStateHashAndUsedAtIsNull(UserExternalAccountService.hash(rawState)))
                .thenReturn(Optional.of(row));
        when(discord.exchangeCode("auth-code", "https://app.example/discord/user"))
                .thenReturn(Optional.of("access-token"));
        when(discord.fetchUserId("access-token")).thenReturn(Optional.of("111111111111111111"));
        when(accounts.findByDiscordUserId("111111111111111111")).thenReturn(Optional.empty());
        when(accounts.findById(userId)).thenReturn(Optional.empty());
        when(accounts.save(any())).thenAnswer(inv -> inv.getArgument(0));
        UserExternalAccountService oauthService = new UserExternalAccountService(
                accounts, bindCodes, "frctup_bot",
                new UserExternalAccountService.DiscordUserOAuthDeps(
                        oauth, discord,
                        new DiscordBotProperties("app-id", "https://bot.example/callback",
                                "https://app.example/discord/user")),
                clock);

        UserExternalAccountView view = oauthService.confirmDiscordOAuth(
                userId, new DiscordUserCallbackRequest(rawState, "auth-code"));

        assertTrue(view.discordLinked());
        assertEquals(Set.of("ALERTS", "CHALLENGES"), view.discordCategories());
        ArgumentCaptor<UserExternalAccount> captor = ArgumentCaptor.forClass(UserExternalAccount.class);
        verify(accounts).save(captor.capture());
        assertEquals("111111111111111111", captor.getValue().getDiscordUserId());
        assertNull(captor.getValue().getDiscordDmChannelId());
        assertNotNull(row.getUsedAt());
    }

    @Test
    void confirmDiscordOAuthRejectsMissingCode() {
        UserDiscordOauthRepository oauth = mock(UserDiscordOauthRepository.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        UserExternalAccountService oauthService = new UserExternalAccountService(
                accounts, bindCodes, "frctup_bot",
                new UserExternalAccountService.DiscordUserOAuthDeps(
                        oauth, discord,
                        new DiscordBotProperties("app-id", "https://bot.example/callback",
                                "https://app.example/discord/user")),
                clock);

        assertThrows(ApiException.class, () -> oauthService.confirmDiscordOAuth(
                userId, new DiscordUserCallbackRequest("state", "")));
        verify(accounts, never()).save(any());
    }

    @Test
    void confirmDiscordOAuthRejectsStateBelongingToAnotherUser() {
        UserDiscordOauthRepository oauth = mock(UserDiscordOauthRepository.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        String rawState = "state-token";
        UserDiscordOauth row = new UserDiscordOauth(
                UUID.randomUUID(), UUID.randomUUID(), UserExternalAccountService.hash(rawState),
                NOW.plusSeconds(600));
        when(oauth.findByStateHashAndUsedAtIsNull(UserExternalAccountService.hash(rawState)))
                .thenReturn(Optional.of(row));
        UserExternalAccountService oauthService = new UserExternalAccountService(
                accounts, bindCodes, "frctup_bot",
                new UserExternalAccountService.DiscordUserOAuthDeps(
                        oauth, discord,
                        new DiscordBotProperties("app-id", "https://bot.example/callback",
                                "https://app.example/discord/user")),
                clock);

        assertThrows(ApiException.class, () -> oauthService.confirmDiscordOAuth(
                userId, new DiscordUserCallbackRequest(rawState, "auth-code")));
        verify(discord, never()).exchangeCode(any(), any());
    }

    @Test
    void confirmDiscordOAuthRejectsMissingUserIdFromDiscord() {
        UserDiscordOauthRepository oauth = mock(UserDiscordOauthRepository.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        String rawState = "state-token";
        UserDiscordOauth row = new UserDiscordOauth(
                UUID.randomUUID(), userId, UserExternalAccountService.hash(rawState), NOW.plusSeconds(600));
        when(oauth.findByStateHashAndUsedAtIsNull(UserExternalAccountService.hash(rawState)))
                .thenReturn(Optional.of(row));
        when(discord.exchangeCode("auth-code", "https://app.example/discord/user"))
                .thenReturn(Optional.of("access-token"));
        when(discord.fetchUserId("access-token")).thenReturn(Optional.empty());
        UserExternalAccountService oauthService = new UserExternalAccountService(
                accounts, bindCodes, "frctup_bot",
                new UserExternalAccountService.DiscordUserOAuthDeps(
                        oauth, discord,
                        new DiscordBotProperties("app-id", "https://bot.example/callback",
                                "https://app.example/discord/user")),
                clock);

        assertThrows(ApiException.class, () -> oauthService.confirmDiscordOAuth(
                userId, new DiscordUserCallbackRequest(rawState, "auth-code")));
        verify(accounts, never()).save(any());
    }
}
