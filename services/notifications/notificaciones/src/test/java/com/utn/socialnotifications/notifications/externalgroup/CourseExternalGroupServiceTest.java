package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CourseExternalGroupServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");

    private CourseExternalGroupRepository groups;
    private CourseExternalBindCodeRepository codes;
    private TelegramChannel telegram;
    private DiscordChannel discord;
    private CourseExternalGroupService service;
    private UUID courseId;
    private UUID professorId;

    @BeforeEach
    void setUp() {
        groups = mock(CourseExternalGroupRepository.class);
        codes = mock(CourseExternalBindCodeRepository.class);
        telegram = mock(TelegramChannel.class);
        discord = mock(DiscordChannel.class);
        service = new CourseExternalGroupService(groups, codes, "facultad_bot",
                Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord);
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        when(discord.isConfigured()).thenReturn(true);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        when(groups.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(groups.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(codes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(codes.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(courseId, professorId)).thenReturn(List.of());
    }

    @Test
    void viewHidesTheChatId() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setTelegramChatId("-100");
        group.setTelegramInviteUrl("https://t.me/+abc");
        group.setDiscordGuildId("111111111111111111");
        group.setDiscordChannelId("222222222222222222");
        group.setDiscordInviteUrl("https://discord.gg/curso");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.view(courseId);

        assertEquals("https://t.me/+abc", view.telegramJoinUrl());
        assertEquals("https://discord.gg/curso", view.discordJoinUrl());
        assertTrue(view.telegramReady());
        assertTrue(view.discordReady());
        assertTrue(view.discordBotReady());
        assertEquals("111111111111111111", view.discordGuildId());
        assertEquals("222222222222222222", view.discordChannelId());
    }

    @Test
    void emptyCourseHasNoInvites() {
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        ExternalGroupView view = service.view(courseId);

        assertNull(view.telegramJoinUrl());
        assertFalse(view.telegramReady());
        assertFalse(view.discordReady());
    }

    @Test
    void updateRejectsALookalikeHostAndSavesNothing() {
        assertThrows(ApiException.class, () -> service.update(courseId, professorId,
                new UpdateExternalGroupRequest(null, "https://discord.com.evil.com/invite/x")));

        verify(groups, never()).save(any());
    }

    @Test
    void updateStoresOnlyAllowedUrlsAndABlankClearsTheField() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setDiscordInviteUrl("https://discord.gg/old");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.update(courseId, professorId, new UpdateExternalGroupRequest(
                "https://t.me/+curso",
                "  "));

        assertEquals("https://t.me/+curso", view.telegramJoinUrl());
        assertNull(view.discordJoinUrl());
        assertFalse(view.discordReady());
        assertFalse(view.discordBotReady());
    }

    @Test
    void aNewBindCodeInvalidatesThePreviousOne() {
        CourseExternalBindCode previous = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, "a".repeat(64), NOW.plusSeconds(60));
        when(codes.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(courseId, professorId))
                .thenReturn(List.of(previous));

        TelegramBindCodeResponse response = service.issueBindCode(courseId, professorId);

        assertTrue(response.deepLink().startsWith("https://t.me/facultad_bot?startgroup="));
        assertEquals(NOW.plus(CourseExternalGroupService.CODE_TTL), response.expiresAt());
        assertEquals(NOW, previous.getUsedAt());
        ArgumentCaptor<CourseExternalBindCode> saved = ArgumentCaptor.forClass(CourseExternalBindCode.class);
        verify(codes).save(saved.capture());
        assertTrue(response.deepLink().endsWith("&admin=invite_users+post_messages"));
        String raw = response.deepLink().substring(response.deepLink().indexOf("startgroup=") + "startgroup=".length(),
                response.deepLink().indexOf("&admin="));
        assertEquals(CourseExternalGroupService.hash(raw), saved.getValue().getCodeHash());
        assertTrue(saved.getValue().isUnused());
    }

    @Test
    void anExpiredOrForeignOrReusedCodeDoesNotBindTheGroup() {
        CourseExternalBindCode expired = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash("expired-code"), NOW);
        when(codes.findByCodeHashAndUsedAtIsNull(CourseExternalGroupService.hash("expired-code")))
                .thenReturn(Optional.of(expired));
        when(codes.findByCodeHashAndUsedAtIsNull(CourseExternalGroupService.hash("missing")))
                .thenReturn(Optional.empty());

        assertTrue(service.confirmBind("expired-code", "-100").isEmpty());
        assertTrue(service.confirmBind("missing", "-100").isEmpty());
        assertTrue(service.confirmBind("missing", "not-a-chat").isEmpty());
        verify(groups, never()).save(any());
        assertTrue(expired.isUnused());
    }

    @Test
    void aFreshCodeBindsOnlyThatCourse() {
        String raw = "fresh-code";
        CourseExternalBindCode code = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash(raw), NOW.plusSeconds(30));
        when(codes.findByCodeHashAndUsedAtIsNull(code.getCodeHash())).thenReturn(Optional.of(code));
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        assertEquals(Optional.of(courseId), service.confirmBind(raw, "-100200"));

        assertEquals(NOW, code.getUsedAt());
        ArgumentCaptor<CourseExternalGroup> saved = ArgumentCaptor.forClass(CourseExternalGroup.class);
        verify(groups).save(saved.capture());
        assertEquals("-100200", saved.getValue().getTelegramChatId());
        assertEquals(courseId, saved.getValue().getCourseId());
    }

    @Test
    void aPrivateChatIdDoesNotBindTheGroup() {
        assertFalse(CourseExternalGroupService.isGroupChatId("12345"));
        assertFalse(CourseExternalGroupService.isGroupChatId("0"));
        assertTrue(CourseExternalGroupService.isGroupChatId("-100200"));

        String raw = "fresh-code";
        CourseExternalBindCode code = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash(raw), NOW.plusSeconds(30));
        when(codes.findByCodeHashAndUsedAtIsNull(code.getCodeHash())).thenReturn(Optional.of(code));

        assertTrue(service.confirmBind(raw, "12345").isEmpty());

        verify(groups, never()).save(any());
        assertTrue(code.isUnused());
    }

    @Test
    void blank_bot_username_uses_generic_bot_in_deep_link() {
        service = new CourseExternalGroupService(groups, codes, " ", Clock.fixed(NOW, ZoneOffset.UTC));

        TelegramBindCodeResponse response = service.issueBindCode(courseId, professorId);

        assertTrue(response.deepLink().startsWith("https://t.me/bot?startgroup="));
    }

    @Test
    void save_telegram_invite_ignores_invalid_or_missing_group() {
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        service.saveTelegramInvite(courseId, "https://evil.example/invite");
        service.saveTelegramInvite(courseId, "https://t.me/+abc");

        verify(groups).findById(courseId);
        verify(groups, never()).save(any());
    }

    @Test
    void save_telegram_invite_trims_and_persists_existing_group() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        service.saveTelegramInvite(courseId, " https://t.me/+abc ");

        assertEquals("https://t.me/+abc", group.getTelegramInviteUrl());
        verify(groups).save(group);
    }

    @Test
    void invalid_group_chat_ids_are_rejected() {
        assertFalse(CourseExternalGroupService.isGroupChatId(null));
        assertFalse(CourseExternalGroupService.isGroupChatId("abc"));
        assertFalse(CourseExternalGroupService.isGroupChatId("-999999999999999999999999"));
    }

    @Test
    void updateSetsThreadsWithoutTouchingTheLifecycle() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setStatus("CLOSED");
        group.setClosedAt(NOW);
        group.setClosedBy(professorId);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        UpdateExternalGroupRequest req = new UpdateExternalGroupRequest(
                "https://t.me/+nuevo", "https://discord.gg/nuevo",
                12345L, "987654321098765432", "Foro General");

        ExternalGroupView view = service.update(courseId, professorId, req);

        assertEquals("CLOSED", view.status());
        assertEquals(12345L, view.telegramThreadId());
        assertEquals("987654321098765432", view.discordThreadId());
        assertEquals("Foro General", view.discordThreadName());
        assertEquals("CLOSED", group.getStatus());
        assertEquals(NOW, group.getClosedAt());
    }

    @Test
    void updateRejectsInvalidDiscordThreadId() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        UpdateExternalGroupRequest req = new UpdateExternalGroupRequest(
                null, null, null, "invalid-thread-id!", null);

        assertThrows(ApiException.class, () -> service.update(courseId, professorId, req));
    }

    @Test
    void closeCampaignPausesTheGroupAndKeepsEverythingElse() {
        CourseExternalGroup group = boundGroup();
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.closeCampaign(courseId, professorId);

        assertEquals("CLOSED", view.status());
        assertEquals(NOW, view.closedAt());
        assertNull(view.telegramJoinUrl());
        assertNull(view.discordJoinUrl());
        assertEquals("CLOSED", group.getStatus());
        assertEquals(professorId, group.getClosedBy());
        assertEquals("-100200", group.getTelegramChatId());
        assertEquals("https://t.me/+join_req_abc", group.getTelegramInviteUrl());
        verify(telegram, never()).send(any(), any(), any());
        verify(telegram, never()).revokeInvite(any(), any());
        verify(discord, never()).sendToChannel(any(), any());
        verify(groups).saveAndFlush(group);
    }

    @Test
    void closeCampaignIsIdempotentWhenAlreadyClosed() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setStatus("CLOSED");
        group.setClosedAt(NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.closeCampaign(courseId, professorId);

        assertEquals("CLOSED", view.status());
        verify(groups, never()).saveAndFlush(any());
    }

    @Test
    void closeCampaignReturnsEmptyWhenGroupNotFound() {
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        ExternalGroupView view = service.closeCampaign(courseId, professorId);

        assertNull(view.telegramJoinUrl());
        verify(groups, never()).saveAndFlush(any());
    }

    @Test
    void reopenCampaignBringsBackTheSameGroupAndInvites() {
        CourseExternalGroup group = boundGroup();
        group.setStatus("CLOSED");
        group.setClosedAt(NOW);
        group.setClosedBy(professorId);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.reopenCampaign(courseId, professorId);

        assertEquals("ACTIVE", view.status());
        assertNull(view.closedAt());
        assertEquals("https://t.me/+join_req_abc", view.telegramJoinUrl());
        assertTrue(view.telegramReady());
        assertTrue(view.discordReady());
        assertNull(group.getClosedBy());
    }

    @Test
    void reopenCampaignOnAnActiveGroupChangesNothing() {
        CourseExternalGroup group = boundGroup();
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.reopenCampaign(courseId, professorId);

        assertEquals("ACTIVE", view.status());
        verify(groups, never()).saveAndFlush(any());
    }

    @Test
    void purgeSaysGoodbyeRevokesTheInviteAndDeletesTheRow() {
        CourseExternalGroup group = boundGroup();
        group.setTelegramThreadId(555L);
        group.setDiscordThreadId("999999999999999999");
        group.setDiscordThreadName("Canal Dudas");
        CourseExternalBindCode pending = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, "a".repeat(64), NOW.plusSeconds(60));
        when(codes.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(courseId, professorId))
                .thenReturn(List.of(pending));
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.purge(courseId, professorId);

        verify(telegram).send("-100200", CourseExternalGroupService.FAREWELL_MESSAGE, 555L);
        verify(telegram).revokeInvite("-100200", "https://t.me/+join_req_abc");
        verify(discord).sendToChannel("222222222222222222", CourseExternalGroupService.FAREWELL_MESSAGE);
        verify(groups).delete(group);
        assertEquals(NOW, pending.getUsedAt());
        assertFalse(view.telegramReady());
        assertFalse(view.discordReady());
    }

    @Test
    void purgeWithOnlyTelegramDoesNotCallDiscord() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setTelegramChatId("-100200");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        service.purge(courseId, professorId);

        verify(telegram).send("-100200", CourseExternalGroupService.FAREWELL_MESSAGE, null);
        verify(telegram, never()).revokeInvite(any(), any());
        verify(discord, never()).sendToChannel(any(), any());
        verify(groups).delete(group);
    }

    @Test
    void purgeWithOnlyDiscordDoesNotCallTelegram() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setDiscordGuildId("111111111111111111");
        group.setDiscordChannelId("222222222222222222");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        service.purge(courseId, professorId);

        verify(discord).sendToChannel("222222222222222222", CourseExternalGroupService.FAREWELL_MESSAGE);
        verify(telegram, never()).send(any(), any(), any());
        verify(groups).delete(group);
    }

    @Test
    void purgeOfAnUnknownCourseDeletesNothing() {
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        ExternalGroupView view = service.purge(courseId, professorId);

        assertFalse(view.telegramReady());
        verify(groups, never()).delete(any());
        verify(telegram, never()).send(any(), any(), any());
    }

    @Test
    void bindingAPausedCourseReactivatesIt() {
        String raw = "fresh-code";
        CourseExternalBindCode code = new CourseExternalBindCode(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash(raw), NOW.plusSeconds(30));
        when(codes.findByCodeHashAndUsedAtIsNull(code.getCodeHash())).thenReturn(Optional.of(code));
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setStatus("CLOSED");
        group.setClosedAt(NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        service.confirmBind(raw, "-100300");

        assertEquals("ACTIVE", group.getStatus());
        assertNull(group.getClosedAt());
        assertEquals("-100300", group.getTelegramChatId());
    }

    @Test
    void aGroupUpgradedToASupergroupKeepsReceivingPosts() {
        CourseExternalGroup group = boundGroup();
        when(groups.findByTelegramChatId("-100200")).thenReturn(List.of(group));

        service.migrateTelegramChat("-100200", "-1001234567890");

        assertEquals("-1001234567890", group.getTelegramChatId());
        verify(groups).save(group);
    }

    @Test
    void aMigrationWithAnInvalidChatIdIsIgnored() {
        service.migrateTelegramChat("-100200", "12345");
        service.migrateTelegramChat(null, "-100");

        verify(groups, never()).findByTelegramChatId(any());
        verify(groups, never()).save(any());
    }

    @Test
    void issueDiscordInviteRequiresAConfiguredBot() {
        assertThrows(ApiException.class, () -> service.issueDiscordInvite(courseId, professorId));
    }

    @Test
    void issueDiscordInviteReturnsAuthorizeUrlAndInvalidatesThePreviousState() {
        CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
        CourseDiscordBotInvite previous = new CourseDiscordBotInvite(
                UUID.randomUUID(), courseId, professorId, "b".repeat(64), NOW.plusSeconds(60));
        when(invites.findByCourseIdAndProfessorUserIdAndUsedAtIsNull(courseId, professorId))
                .thenReturn(List.of(previous));
        when(invites.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        CourseExternalGroupService botService = new CourseExternalGroupService(
                groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord,
                new CourseExternalGroupService.DiscordInviteDeps(
                        invites, new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);

        DiscordBotInviteResponse response = botService.issueDiscordInvite(courseId, professorId);

        assertTrue(response.inviteUrl().startsWith("https://discord.com/oauth2/authorize?client_id=app-id"));
        assertTrue(response.inviteUrl().contains("permissions=3072"));
        assertTrue(response.inviteUrl().contains("scope=bot"));
        assertTrue(response.inviteUrl().contains("redirect_uri=https%3A%2F%2Fapp.example%2Fdiscord%2Fcallback"));
        assertEquals(NOW.plus(CourseExternalGroupService.DISCORD_INVITE_TTL), response.expiresAt());
        assertEquals(NOW, previous.getUsedAt());
        ArgumentCaptor<CourseDiscordBotInvite> saved = ArgumentCaptor.forClass(CourseDiscordBotInvite.class);
        verify(invites).save(saved.capture());
        assertTrue(saved.getValue().isUnused());
    }

    @Test
    void confirmDiscordInviteStoresTheGuildAndClearsAPreviousChannel() {
        CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
        String raw = "invite-state";
        CourseDiscordBotInvite invite = new CourseDiscordBotInvite(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash(raw), NOW.plusSeconds(60));
        when(invites.findByStateHashAndUsedAtIsNull(CourseExternalGroupService.hash(raw)))
                .thenReturn(Optional.of(invite));
        CourseExternalGroup group = boundGroup();
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        CourseExternalGroupService botService = new CourseExternalGroupService(
                groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord,
                new CourseExternalGroupService.DiscordInviteDeps(
                        invites, new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);

        when(discord.exchangeBotCode("bot-code", "https://app.example/discord/callback"))
                .thenReturn(Optional.of("999999999999999999"));
        ExternalGroupView view = botService.confirmDiscordInvite(courseId, professorId,
                new DiscordBotCallbackRequest(raw, "bot-code", "999999999999999999"));

        assertEquals("999999999999999999", group.getDiscordGuildId());
        assertNull(group.getDiscordChannelId());
        assertFalse(view.discordReady());
        assertEquals(NOW, invite.getUsedAt());
    }

    @Test
    void confirmDiscordInviteRejectsAMissingGuild() {
        CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
        CourseExternalGroupService botService = new CourseExternalGroupService(
                groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord,
                new CourseExternalGroupService.DiscordInviteDeps(
                        invites, new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);

        assertThrows(ApiException.class, () -> botService.confirmDiscordInvite(courseId, professorId,
                new DiscordBotCallbackRequest("state", "")));
        verify(groups, never()).save(any());
    }

    @Test
    void listDiscordChannelsRequiresAStoredGuild() {
        CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
        CourseExternalGroupService botService = new CourseExternalGroupService(
                groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord,
                new CourseExternalGroupService.DiscordInviteDeps(
                        invites, new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);
        when(groups.findById(courseId)).thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> botService.listDiscordChannels(courseId));
    }

    @Test
    void updateStoresADiscordChannelId() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setDiscordGuildId("111111111111111111");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.update(courseId, professorId, new UpdateExternalGroupRequest(
                null, null, null, null, null, null, "222222222222222222"));

        assertEquals("222222222222222222", group.getDiscordChannelId());
        assertTrue(view.discordReady());
        assertTrue(view.discordBotReady());
    }

    @Test
    void aCourseWithoutGuildAndChannelIsNotDiscordReady() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        ExternalGroupView view = service.view(courseId);

        assertFalse(view.discordReady());
        assertFalse(view.discordBotReady());
        assertNull(view.discordGuildId());
    }

    @Test
    void updateRejectsDiscordChannelIdNotBelongingToLinkedGuild() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setDiscordGuildId("111111111111111111");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        when(discord.listTextChannels("111111111111111111")).thenReturn(Optional.of(List.of(
                new DiscordGuildChannelView("333333333333333333", "general", 0))));

        assertThrows(ApiException.class, () -> service.update(courseId, professorId,
                new UpdateExternalGroupRequest(null, null, null, null, null, null, "222222222222222222")));
    }

    @Test
    void confirmDiscordInviteRejectsMismatchingGuild() {
        CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
        String raw = "invite-state";
        CourseDiscordBotInvite invite = new CourseDiscordBotInvite(
                UUID.randomUUID(), courseId, professorId, CourseExternalGroupService.hash(raw), NOW.plusSeconds(60));
        when(invites.findByStateHashAndUsedAtIsNull(CourseExternalGroupService.hash(raw)))
                .thenReturn(Optional.of(invite));
        CourseExternalGroupService botService = new CourseExternalGroupService(
                groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC), telegram, discord,
                new CourseExternalGroupService.DiscordInviteDeps(
                        invites, new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);

        when(discord.exchangeBotCode("bot-code", "https://app.example/discord/callback"))
                .thenReturn(Optional.of("888888888888888888"));

        assertThrows(ApiException.class, () -> botService.confirmDiscordInvite(courseId, professorId,
                new DiscordBotCallbackRequest(raw, "bot-code", "999999999999999999")));
    }

    private CourseExternalGroup boundGroup() {
        CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setTelegramChatId("-100200");
        group.setTelegramInviteUrl("https://t.me/+join_req_abc");
        group.setDiscordGuildId("111111111111111111");
        group.setDiscordChannelId("222222222222222222");
        group.setDiscordInviteUrl("https://discord.gg/curso");
        return group;
    }

    @Test
    void savingAnInviteAnnouncesItWithTheViewBeforeTheChange() {
        final java.util.List<ExternalGroupView> befores = new java.util.ArrayList<>();
        final java.util.List<CourseExternalGroup> afters = new java.util.ArrayList<>();
        service = new CourseExternalGroupService(groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC),
                telegram, discord, (group, before) -> {
                    afters.add(group);
                    befores.add(before);
                });
        CourseExternalGroup existing = new CourseExternalGroup(courseId, professorId, NOW);
        existing.setTelegramInviteUrl("https://t.me/+viejo");
        when(groups.findById(courseId)).thenReturn(java.util.Optional.of(existing));

        service.update(courseId, professorId, new UpdateExternalGroupRequest(null, "https://discord.gg/curso"));
        service.saveTelegramInvite(courseId, "https://t.me/+nuevo");

        org.assertj.core.api.Assertions.assertThat(befores).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(befores.get(0).discordJoinUrl()).isNull();
        org.assertj.core.api.Assertions.assertThat(befores.get(1).telegramJoinUrl()).isEqualTo("https://t.me/+viejo");
        org.assertj.core.api.Assertions.assertThat(afters.get(1).getTelegramInviteUrl()).isEqualTo("https://t.me/+nuevo");
    }

    @Test
    void reopeningAnnouncesTheInvitesThePauseHid() {
        final java.util.List<ExternalGroupView> befores = new java.util.ArrayList<>();
        service = new CourseExternalGroupService(groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC),
                telegram, discord, (group, before) -> befores.add(before));
        CourseExternalGroup closed = new CourseExternalGroup(courseId, professorId, NOW);
        closed.setDiscordInviteUrl("https://discord.gg/curso");
        closed.setStatus("CLOSED");
        when(groups.findById(courseId)).thenReturn(java.util.Optional.of(closed));

        service.reopenCampaign(courseId, professorId);

        org.assertj.core.api.Assertions.assertThat(befores).singleElement()
                .satisfies(before -> org.assertj.core.api.Assertions.assertThat(before.discordJoinUrl()).isNull());
    }

    @Test
    void aNewTelegramInviteFromTheBotStampsTheGroupWithItsTime() {
        final Instant earlier = NOW.minusSeconds(3600);
        CourseExternalGroup bound = new CourseExternalGroup(courseId, professorId, earlier);
        bound.touch(professorId, earlier);
        when(groups.findById(courseId)).thenReturn(java.util.Optional.of(bound));

        service.saveTelegramInvite(courseId, " https://t.me/+nuevo ");

        org.assertj.core.api.Assertions.assertThat(bound.getTelegramInviteUrl()).isEqualTo("https://t.me/+nuevo");
        org.assertj.core.api.Assertions.assertThat(bound.getUpdatedAt()).isEqualTo(NOW);
        org.assertj.core.api.Assertions.assertThat(bound.getUpdatedBy()).isEqualTo(professorId);
    }

    @Test
    void theSameTelegramInviteAgainChangesNothing() {
        final Instant earlier = NOW.minusSeconds(3600);
        CourseExternalGroup bound = new CourseExternalGroup(courseId, professorId, earlier);
        bound.setTelegramInviteUrl("https://t.me/+igual");
        bound.touch(professorId, earlier);
        when(groups.findById(courseId)).thenReturn(java.util.Optional.of(bound));

        service.saveTelegramInvite(courseId, "https://t.me/+igual");

        org.assertj.core.api.Assertions.assertThat(bound.getUpdatedAt()).isEqualTo(earlier);
        org.mockito.Mockito.verify(groups, org.mockito.Mockito.never()).save(bound);
    }
}
