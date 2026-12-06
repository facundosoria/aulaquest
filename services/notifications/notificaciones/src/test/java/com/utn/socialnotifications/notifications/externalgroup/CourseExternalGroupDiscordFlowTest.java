package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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

/** Every way the Discord bot callback is refused, listing the guild channels, and unlinking a group. */
class CourseExternalGroupDiscordFlowTest {

    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");
    private static final String STATE = "invite-state";
    private static final String GUILD = "999999999999999999";

    private final CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
    private final CourseExternalBindCodeRepository codes = mock(CourseExternalBindCodeRepository.class);
    private final CourseDiscordBotInviteRepository invites = mock(CourseDiscordBotInviteRepository.class);
    private final TelegramChannel telegram = mock(TelegramChannel.class);
    private final DiscordChannel discord = mock(DiscordChannel.class);
    private final UUID courseId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private CourseExternalGroupService service;

    @BeforeEach
    void setUp() {
        when(discord.isConfigured()).thenReturn(true);
        when(discord.isUserOAuthConfigured()).thenReturn(true);
        when(groups.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(groups.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        service = new CourseExternalGroupService(groups, codes, "facultad_bot", Clock.fixed(NOW, ZoneOffset.UTC),
                telegram, discord, new CourseExternalGroupService.DiscordInviteDeps(invites,
                new DiscordBotProperties("app-id", "https://app.example/discord/callback")),
                ExternalInvitationAnnouncer.NONE);
    }

    @Test
    void aCallbackWithoutStateIsRefused() {
        assertRefused(null);
        assertRefused(new DiscordBotCallbackRequest(" ", "code", null));
    }

    @Test
    void anUnknownOrUsedStateIsRefused() {
        when(invites.findByStateHashAndUsedAtIsNull(anyString())).thenReturn(Optional.empty());

        assertRefused(new DiscordBotCallbackRequest(STATE, "code", null));
    }

    @Test
    void anExpiredStateIsRefused() {
        stored(courseId, professorId, NOW);

        assertRefused(new DiscordBotCallbackRequest(STATE, "code", null));
    }

    @Test
    void aStateOfAnotherCourseOrProfessorIsRefused() {
        stored(UUID.randomUUID(), professorId, NOW.plusSeconds(60));
        assertRefused(new DiscordBotCallbackRequest(STATE, "code", null));

        stored(courseId, UUID.randomUUID(), NOW.plusSeconds(60));
        assertRefused(new DiscordBotCallbackRequest(STATE, "code", null));
    }

    @Test
    void aCodeDiscordRejectsIsRefused() {
        stored(courseId, professorId, NOW.plusSeconds(60));
        when(discord.exchangeBotCode(anyString(), anyString())).thenReturn(Optional.empty());

        assertRefused(new DiscordBotCallbackRequest(STATE, "code", null));
    }

    @Test
    void aClosedGroupIsReopenedWhenTheBotJoinsANewServer() {
        stored(courseId, professorId, NOW.plusSeconds(60));
        when(discord.exchangeBotCode(anyString(), anyString())).thenReturn(Optional.of(GUILD));
        final CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        service.closeCampaign(courseId, professorId);

        service.confirmDiscordInvite(courseId, professorId, new DiscordBotCallbackRequest(STATE, "code", " "));

        assertThat(group.getDiscordGuildId()).isEqualTo(GUILD);
        assertThat(service.view(courseId)).isNotNull();
    }

    @Test
    void theChannelsOfTheBotsServerAreListed() {
        final CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setDiscordGuildId(GUILD);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        final List<DiscordGuildChannelView> channels = List.of(new DiscordGuildChannelView("1", "general", 0));
        when(discord.listTextChannels(GUILD)).thenReturn(Optional.of(channels), Optional.empty());

        assertThat(service.listDiscordChannels(courseId).channels()).isEqualTo(channels);
        assertThrows(ApiException.class, () -> service.listDiscordChannels(courseId));
    }

    @Test
    void unlinkingClearsOnlyThatNetwork() {
        final CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setTelegramChatId("-1001");
        group.setDiscordGuildId(GUILD);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));

        service.unlink(courseId, professorId, "TELEGRAM");
        assertThat(group.getTelegramChatId()).isNull();
        assertThat(group.getDiscordGuildId()).isEqualTo(GUILD);

        service.unlink(courseId, professorId, "discord");
        assertThat(group.getDiscordGuildId()).isNull();

        assertThrows(ApiException.class, () -> service.unlink(courseId, professorId, "slack"));
    }

    @Test
    void aTelegramChatIsReleasedOnlyWhenTheCourseHasAGroup() {
        final CourseExternalGroup group = new CourseExternalGroup(courseId, professorId, NOW);
        group.setTelegramChatId("-1001");
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        final UUID other = UUID.randomUUID();
        when(groups.findById(other)).thenReturn(Optional.empty());

        service.releaseTelegram(courseId);
        service.releaseTelegram(other);

        assertThat(group.getTelegramChatId()).isNull();
        verify(groups).save(group);
    }

    private void stored(final UUID course, final UUID professor, final Instant expires) {
        when(invites.findByStateHashAndUsedAtIsNull(CourseExternalGroupService.hash(STATE))).thenReturn(Optional.of(
                new CourseDiscordBotInvite(UUID.randomUUID(), course, professor, CourseExternalGroupService.hash(STATE),
                        expires)));
    }

    private void assertRefused(final DiscordBotCallbackRequest request) {
        assertThrows(ApiException.class, () -> service.confirmDiscordInvite(courseId, professorId, request));
        verify(groups, never()).save(any());
    }
}
