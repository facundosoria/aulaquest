package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel.TelegramUpdate;
import com.utn.socialnotifications.notifications.useraccount.PersonalBindOutcome;
import com.utn.socialnotifications.notifications.useraccount.UserExternalAccountService;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TelegramBindPollerTest {

    private static final String TOKEN = "test_bot_token";
    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private CourseExternalGroupService groupService;
    private UserExternalAccountService userAccountService;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        groupService = mock(CourseExternalGroupService.class);
        userAccountService = mock(UserExternalAccountService.class);
    }

    @Test
    void poll_creates_join_request_invite_and_saves_when_bind_is_confirmed() {
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                            "result": [
                                {
                                    "update_id": 42,
                                    "message": {
                                        "text": "/start BIND_ABC123",
                                        "chat": {"id": "-100999"}
                                    }
                                }
                            ]
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo("/bot" + TOKEN + "/createChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100999"))
                .andExpect(jsonPath("$.creates_join_request").value(true))
                .andRespond(withSuccess("""
                        {
                            "ok": true,
                            "result": {
                                "invite_link": "https://t.me/+join_req_42",
                                "creates_join_request": true
                            }
                        }
                        """, MediaType.APPLICATION_JSON));

        UUID courseId = UUID.randomUUID();
        when(groupService.confirmBind("BIND_ABC123", "-100999")).thenReturn(Optional.of(courseId));

        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());
        TelegramBindPoller poller = new TelegramBindPoller(channel, groupService, userAccountService);

        poller.poll();

        verify(groupService).confirmBind("BIND_ABC123", "-100999");
        verify(groupService).saveTelegramInvite(courseId, "https://t.me/+join_req_42");
        server.verify();
    }

    @Test
    void poll_falls_back_to_export_invite_when_create_chat_invite_fails() {
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                            "result": [
                                {
                                    "update_id": 43,
                                    "message": {
                                        "text": "/start BIND_FALLBACK",
                                        "chat": {"id": "-100888"}
                                    }
                                }
                            ]
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo("/bot" + TOKEN + "/createChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        server.expect(requestTo("/bot" + TOKEN + "/exportChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100888"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":"https://t.me/+fallback_exported"}
                        """, MediaType.APPLICATION_JSON));

        UUID courseId = UUID.randomUUID();
        when(groupService.confirmBind("BIND_FALLBACK", "-100888")).thenReturn(Optional.of(courseId));

        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());
        TelegramBindPoller poller = new TelegramBindPoller(channel, groupService, userAccountService);

        poller.poll();

        verify(groupService).saveTelegramInvite(courseId, "https://t.me/+fallback_exported");
        server.verify();
    }

    @Test
    void revoke_chat_invite_link_revokes_link_with_mock_server() {
        server.expect(requestTo("/bot" + TOKEN + "/revokeChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100777"))
                .andExpect(jsonPath("$.invite_link").value("https://t.me/+to_revoke"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":{"is_revoked":true}}
                        """, MediaType.APPLICATION_JSON));

        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());
        boolean revoked = channel.revokeInvite("-100777", "https://t.me/+to_revoke");

        assertTrue(revoked);
        server.verify();
    }

    @Test
    void revoke_chat_invite_link_handles_server_error() {
        server.expect(requestTo("/bot" + TOKEN + "/revokeChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());
        boolean revoked = channel.revokeInvite("-100777", "https://t.me/+to_revoke");

        assertFalse(revoked);
        server.verify();
    }

    @Test
    void poll_skips_when_channel_is_not_configured() {
        TelegramChannel unconfiguredChannel = new TelegramChannel();
        TelegramBindPoller poller = new TelegramBindPoller(unconfiguredChannel, groupService, userAccountService);

        poller.poll();

        verify(groupService, never()).confirmBind(any(), any());
    }

    @Test
    void poll_skips_when_update_has_no_bind_code() {
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                            "result": [
                                {
                                    "update_id": 50,
                                    "message": {
                                        "text": "hello regular message",
                                        "chat": {"id": "-100999"}
                                    }
                                }
                            ]
                        }
                        """, MediaType.APPLICATION_JSON));

        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());
        TelegramBindPoller poller = new TelegramBindPoller(channel, groupService, userAccountService);

        poller.poll();

        verify(groupService, never()).confirmBind(any(), any());
        server.verify();
    }

    @Test
    void poll_tells_the_group_when_the_code_does_not_bind_it() {
        expectUpdates(51, "/start INVALID_CODE", "-100999");
        expectMessage("-100999", TelegramBindPoller.INVALID_GROUP_CODE_MESSAGE);
        when(groupService.confirmBind("INVALID_CODE", "-100999")).thenReturn(Optional.empty());

        poller().poll();

        verify(groupService).confirmBind("INVALID_CODE", "-100999");
        verify(groupService, never()).saveTelegramInvite(any(), any());
        server.verify();
    }

    @Test
    void poll_confirms_personal_bind_and_sends_direct_ack_when_chat_is_private() {
        expectUpdates(60, "/start USER_BIND_123", "987654321");
        expectMessage("987654321", TelegramBindPoller.PERSONAL_BIND_CONFIRMATION);
        when(userAccountService.confirmPersonalBind("USER_BIND_123", "987654321"))
                .thenReturn(PersonalBindOutcome.LINKED);

        poller().poll();

        verify(userAccountService).confirmPersonalBind("USER_BIND_123", "987654321");
        verify(groupService, never()).confirmBind(any(), any());
        server.verify();
    }

    @Test
    void poll_tells_the_student_when_the_personal_code_expired() {
        expectUpdates(61, "/start OLD_CODE", "987654321");
        expectMessage("987654321", TelegramBindPoller.INVALID_PERSONAL_CODE_MESSAGE);
        when(userAccountService.confirmPersonalBind("OLD_CODE", "987654321"))
                .thenReturn(PersonalBindOutcome.INVALID_CODE);

        poller().poll();

        server.verify();
    }

    @Test
    void poll_tells_the_student_when_the_telegram_belongs_to_someone_else() {
        expectUpdates(62, "/start CODE_X", "987654321");
        expectMessage("987654321", TelegramBindPoller.TELEGRAM_IN_USE_MESSAGE);
        when(userAccountService.confirmPersonalBind("CODE_X", "987654321"))
                .thenReturn(PersonalBindOutcome.TELEGRAM_IN_USE);

        poller().poll();

        server.verify();
    }

    @Test
    void poll_explains_how_to_link_when_a_student_starts_the_bot_without_a_code() {
        expectUpdates(63, "/start", "987654321");
        expectMessage("987654321", TelegramBindPoller.NEEDS_LINK_MESSAGE);

        poller().poll();

        verify(userAccountService, never()).confirmPersonalBind(any(), any());
        server.verify();
    }

    @Test
    void poll_stays_quiet_when_start_without_a_code_comes_from_a_group() {
        expectUpdates(64, "/start", "-100999");

        poller().poll();

        verify(groupService, never()).confirmBind(any(), any());
        server.verify();
    }

    @Test
    void poll_follows_a_group_upgraded_to_a_supergroup() {
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                            "result": [
                                {
                                    "update_id": 70,
                                    "message": {
                                        "chat": {"id": "-100999"},
                                        "migrate_to_chat_id": "-1001234567890"
                                    }
                                }
                            ]
                        }
                        """, MediaType.APPLICATION_JSON));

        poller().poll();

        verify(groupService).migrateTelegramChat("-100999", "-1001234567890");
        server.verify();
    }

    @Test
    void anotherInstanceHoldingTheLockSkipsGetUpdates() {
        ValueOperations<String, String> values = redisValues();
        when(values.setIfAbsent(eq(TelegramBindPoller.LOCK_KEY), anyString(), eq(Duration.ofSeconds(30))))
                .thenReturn(false);
        TelegramChannel channel = configuredChannel();

        leader(channel, values).poll();

        verify(channel, never()).poll(anyLong());
    }

    @Test
    void theLeaderPollsFromTheSharedOffsetAndStoresTheNextOne() {
        ValueOperations<String, String> values = redisValues();
        AtomicReference<String> owner = new AtomicReference<>();
        when(values.setIfAbsent(eq(TelegramBindPoller.LOCK_KEY), anyString(), eq(Duration.ofSeconds(30))))
                .thenAnswer(invocation -> {
                    owner.set(invocation.getArgument(1));
                    return true;
                });
        when(values.get(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if (TelegramBindPoller.OFFSET_KEY.equals(key)) {
                return "7";
            }
            return owner.get();
        });
        TelegramChannel channel = configuredChannel();
        when(channel.poll(7L)).thenReturn(List.of(new TelegramUpdate(9L, null, null)));

        leader(channel, values).poll();

        verify(channel).poll(7L);
        verify(values).set(TelegramBindPoller.OFFSET_KEY, "10");
        verify(values).get(TelegramBindPoller.LOCK_KEY);
    }

    @Test
    void aRedisFailureDoesNotCallGetUpdates() {
        ValueOperations<String, String> values = redisValues();
        when(values.setIfAbsent(eq(TelegramBindPoller.LOCK_KEY), anyString(), eq(Duration.ofSeconds(30))))
                .thenThrow(new RedisConnectionFailureException("down"));
        TelegramChannel channel = configuredChannel();

        leader(channel, values).poll();

        verify(channel, never()).poll(anyLong());
    }

    private TelegramBindPoller poller() {
        return new TelegramBindPoller(new TelegramChannel(TOKEN, builder.build()), groupService, userAccountService);
    }

    private static ValueOperations<String, String> redisValues() {
        return mock(ValueOperations.class);
    }

    private static TelegramChannel configuredChannel() {
        TelegramChannel channel = mock(TelegramChannel.class);
        when(channel.isConfigured()).thenReturn(true);
        return channel;
    }

    private TelegramBindPoller leader(final TelegramChannel channel, final ValueOperations<String, String> values) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        return new TelegramBindPoller(channel, groupService, userAccountService, redis);
    }

    private void expectUpdates(final long updateId, final String text, final String chatId) {
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                            "result": [
                                {
                                    "update_id": %d,
                                    "message": {
                                        "text": "%s",
                                        "chat": {"id": "%s"}
                                    }
                                }
                            ]
                        }
                        """.formatted(updateId, text, chatId), MediaType.APPLICATION_JSON));
    }

    private void expectMessage(final String chatId, final String text) {
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value(chatId))
                .andExpect(jsonPath("$.text").value(text))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
    }
}
