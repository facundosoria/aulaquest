package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ExternalGroupBroadcasterTest {

    @Test
    void postsOncePerChannelAndNotOncePerStudent() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        when(telegram.send("-100", "hola curso")).thenReturn(ChannelPost.delivered());
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String channelUri = "https://discord.com/api/v10/channels/222222222222222222/messages";
        server.expect(requestTo(channelUri)).andExpect(method(HttpMethod.POST))
                .andExpect(content().string(
                        "{\"content\":\"hola curso\",\"allowed_mentions\":{\"parse\":[]}}"))
                .andRespond(withNoContent());
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, new DiscordChannel(builder.build(), "bot-token"), ledger,
                ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(eventId, courseId, "hola curso", true, true));

        verify(telegram).send("-100", "hola curso");
        verify(ledger).mark(eventId, CourseExternalBroadcast.TELEGRAM);
        verify(ledger).mark(eventId, CourseExternalBroadcast.DISCORD);
        server.verify();
    }

    @Test
    void aTelegramFailureStillPostsToDiscordAndStaysPending() {
        UUID courseId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("down")).when(telegram).send("-100", "hola");
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.sendToChannel("222222222222222222", "hola")).thenReturn(ChannelPost.delivered());
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, discord, ledger, ExternalGroupBroadcasterTest::noWait);

        assertFalse(broadcaster.publish(UUID.randomUUID(), courseId, "hola", true, true));

        verify(discord).sendToChannel("222222222222222222", "hola");
        verify(ledger).mark(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(
                CourseExternalBroadcast.DISCORD));
        verify(ledger, never()).mark(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(
                CourseExternalBroadcast.TELEGRAM));
    }

    @Test
    void aDiscordRateLimitWaitsAndRetriesTheSameNotice() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String channelUri = "https://discord.com/api/v10/channels/222222222222222222/messages";
        server.expect(requestTo(channelUri)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "2.5"));
        server.expect(requestTo(channelUri)).andRespond(withNoContent());
        List<Long> waits = new ArrayList<>();
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, new DiscordChannel(builder.build(), "bot-token"), ledger, waits::add);

        assertTrue(broadcaster.publish(eventId, courseId, "hola", false, true));

        assertEquals(List.of(2500L), waits);
        verify(ledger).mark(eventId, CourseExternalBroadcast.DISCORD);
        server.verify();
    }

    @Test
    void aLongRetryAfterIsCapped() {
        UUID courseId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        DiscordChannel discord = mock(DiscordChannel.class);
        when(discord.sendToChannel(group.getDiscordChannelId(), "hola"))
                .thenReturn(ChannelPost.retryAfter(30_000L))
                .thenReturn(ChannelPost.delivered());
        List<Long> waits = new ArrayList<>();
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, mock(TelegramChannel.class), discord, mock(ExternalBroadcastLedger.class), waits::add);

        assertTrue(broadcaster.publish(UUID.randomUUID(), courseId, "hola", false, true));

        assertEquals(List.of(ExternalGroupBroadcaster.MAX_WAIT_MILLIS), waits);
    }

    @Test
    void aTelegramBlockDropsTheGroupAndDoesNotRetryIt() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        when(telegram.send("-100", "hola")).thenReturn(ChannelPost.blocked());
        CourseExternalGroupService service = mock(CourseExternalGroupService.class);
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        ExternalGroupBroadcaster broadcaster = new ExternalGroupBroadcaster(
                groups, service, ledger, telegram, mock(DiscordChannel.class),
                ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(eventId, courseId, "hola", true, false));

        verify(service).releaseTelegram(courseId);
        verify(ledger).mark(eventId, CourseExternalBroadcast.TELEGRAM);
        verify(telegram, times(1)).send("-100", "hola");
    }

    @Test
    void anAcceptedChannelIsNotPostedAgain() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        when(ledger.marked(eventId, CourseExternalBroadcast.TELEGRAM)).thenReturn(true);
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, mock(DiscordChannel.class), ledger, ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(eventId, courseId, "hola", true, false));

        verify(telegram, never()).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void closedGroupDoesNotBroadcastToTelegramOrDiscord() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        group.setStatus("CLOSED");
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        DiscordChannel discord = mock(DiscordChannel.class);
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, discord, ledger, ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(eventId, courseId, "hola", true, true));

        verify(telegram, never()).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(telegram, never()).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(discord, never()).sendToChannel(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(ledger, never()).mark(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void broadcastsToTelegramThreadWhenConfigured() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        CourseExternalGroup group = group(courseId);
        group.setTelegramThreadId(777L);
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        TelegramChannel telegram = mock(TelegramChannel.class);
        when(telegram.send("-100", "hola tema", 777L)).thenReturn(ChannelPost.delivered());
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, telegram, mock(DiscordChannel.class), ledger, ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(eventId, courseId, "hola tema", true, false));

        verify(telegram).send("-100", "hola tema", 777L);
        verify(ledger).mark(eventId, CourseExternalBroadcast.TELEGRAM);
    }

    @Test
    void aCourseWithoutGuildAndChannelDoesNotPostToDiscord() {
        UUID courseId = UUID.randomUUID();
        CourseExternalGroup group = new CourseExternalGroup(courseId, UUID.randomUUID(), java.time.Instant.now());
        CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
        DiscordChannel discord = mock(DiscordChannel.class);
        ExternalBroadcastLedger ledger = mock(ExternalBroadcastLedger.class);
        ExternalGroupBroadcaster broadcaster = broadcaster(
                groups, mock(TelegramChannel.class), discord, ledger, ExternalGroupBroadcasterTest::noWait);

        assertTrue(broadcaster.publish(UUID.randomUUID(), courseId, "hola", false, true));

        verify(discord, never()).sendToChannel(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(ledger, never()).mark(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private static void noWait(final long millis) {
        assertTrue(millis >= 0);
    }

    private static CourseExternalGroup group(final UUID courseId) {
        CourseExternalGroup group = new CourseExternalGroup(courseId, UUID.randomUUID(), java.time.Instant.now());
        group.setTelegramChatId("-100");
        group.setDiscordGuildId("111111111111111111");
        group.setDiscordChannelId("222222222222222222");
        return group;
    }

    private static ExternalGroupBroadcaster broadcaster(final CourseExternalGroupRepository groups,
                                                        final TelegramChannel telegram,
                                                        final DiscordChannel discord,
                                                        final ExternalBroadcastLedger ledger,
                                                        final ExternalGroupBroadcaster.DeliveryPause pause) {
        return new ExternalGroupBroadcaster(
                groups, mock(CourseExternalGroupService.class), ledger, telegram, discord, pause);
    }
}
