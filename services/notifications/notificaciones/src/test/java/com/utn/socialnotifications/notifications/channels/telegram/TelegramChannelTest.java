package com.utn.socialnotifications.notifications.channels.telegram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TelegramChannelTest {

    private static final String TOKEN = "123456789:AAAsecret_token";

    @Test
    void aSuccessfulSendIsDelivered() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.telegram.org");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.telegram.org/bot" + TOKEN + "/sendMessage"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", "hola");

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void aForbiddenSendIsBlocked() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.telegram.org");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.telegram.org/bot" + TOKEN + "/sendMessage"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", "hola");

        assertEquals(ChannelPost.Kind.BLOCKED, result.kind());
        server.verify();
    }

    @Test
    void aRateLimitCarriesRetryAfter() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.telegram.org");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.telegram.org/bot" + TOKEN + "/sendMessage"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"ok\":false,\"parameters\":{\"retry_after\":2}}"));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", "hola");

        assertEquals(ChannelPost.Kind.RETRY, result.kind());
        assertEquals(2000L, result.waitMillis());
        server.verify();
    }

    @Test
    void aNetworkFailureIsLoggedWithoutTheBotToken() {
        TelegramChannel channel = new TelegramChannel(TOKEN, failingClient());

        assertRedacted(() -> channel.send("-100200", "hola"));
    }

    @Test
    void aPollFailureIsLoggedWithoutTheBotTokenAndReturnsNothing() {
        TelegramChannel channel = new TelegramChannel(TOKEN, failingClient());

        assertRedacted(() -> assertEquals(List.of(), channel.poll(0)));
    }

    @Test
    void anExportInviteFailureIsLoggedWithoutTheBotTokenAndReturnsNull() {
        TelegramChannel channel = new TelegramChannel(TOKEN, failingClient());

        assertRedacted(() -> assertNull(channel.exportInvite("-100200")));
    }

    @Test
    void send_posts_to_telegram_when_configured() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        channel.send("-100200", "hola \"grupo\"");

        server.verify();
    }

    @Test
    void aBodyWithTabsAndControlCharactersStillPostsValidJson() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String body = "codigo:\tint x = 1;\u0007 \"fin\" \\ ok\nlinea 2";
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andExpect(jsonPath("$.text").value(body))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", body);

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void send_includes_message_thread_id_when_provided() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andExpect(jsonPath("$.message_thread_id").value(987654))
                .andExpect(jsonPath("$.text").value("hola thread"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", "hola thread", 987654L);

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void send_omits_message_thread_id_when_null_or_zero() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andExpect(jsonPath("$.message_thread_id").doesNotExist())
                .andExpect(jsonPath("$.text").value("hola general"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        ChannelPost result = new TelegramChannel(TOKEN, builder.build()).send("-100200", "hola general", 0L);

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void poll_returns_bind_updates_only_for_group_start_commands() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=7"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"result":[
                          {"update_id":8,"message":{"text":"/start CODE_123","chat":{"id":"-100200"}}},
                          {"update_id":9,"message":{"text":"hola","chat":{"id":"-100200"}}},
                          {"update_id":10,"message":{"text":"/start CODE_456","chat":{"id":"123"}}}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        List<TelegramChannel.TelegramUpdate> updates = channel.poll(7);

        assertEquals(List.of(
                new TelegramChannel.TelegramUpdate(8, "CODE_123", "-100200"),
                new TelegramChannel.TelegramUpdate(9, null, null),
                new TelegramChannel.TelegramUpdate(10, "CODE_456", "123")), updates);
        server.verify();
    }

    @Test
    void poll_reports_a_bare_start_only_in_a_private_chat() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"result":[
                          {"update_id":1,"message":{"text":"/start","chat":{"id":"123"}}},
                          {"update_id":2,"message":{"text":"/start@tpi_bot","chat":{"id":"-100200"}}}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        List<TelegramChannel.TelegramUpdate> updates = new TelegramChannel(TOKEN, builder.build()).poll(0);

        assertEquals(List.of(
                new TelegramChannel.TelegramUpdate(1, "", "123"),
                new TelegramChannel.TelegramUpdate(2, null, null)), updates);
        server.verify();
    }

    @Test
    void poll_reports_the_new_id_of_a_group_upgraded_to_a_supergroup() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/getUpdates?timeout=0&offset=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"result":[
                          {"update_id":5,"message":{"chat":{"id":"-100200"},"migrate_to_chat_id":"-1001234567890"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        List<TelegramChannel.TelegramUpdate> updates = new TelegramChannel(TOKEN, builder.build()).poll(0);

        assertEquals(List.of(new TelegramChannel.TelegramUpdate(5, null, "-100200", "-1001234567890")), updates);
        server.verify();
    }

    @Test
    void export_invite_returns_result_when_telegram_accepts() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/exportChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"ok\":true,\"result\":\"https://t.me/+abc\"}",
                        MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        assertEquals("https://t.me/+abc", channel.exportInvite("-100200"));
        server.verify();
    }

    @Test
    void create_join_request_invite_returns_result_when_telegram_accepts() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/createChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andExpect(jsonPath("$.creates_join_request").value(true))
                .andRespond(withSuccess("""
                        {"ok":true,"result":{"invite_link":"https://t.me/+join_req_abc"}}
                        """, MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        assertEquals("https://t.me/+join_req_abc", channel.createJoinRequestInvite("-100200"));
        server.verify();
    }

    @Test
    void create_join_request_invite_falls_back_to_export_invite_on_failure() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/createChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        server.expect(requestTo("/bot" + TOKEN + "/exportChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":\"https://t.me/+fallback_link\"}",
                        MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        assertEquals("https://t.me/+fallback_link", channel.createJoinRequestInvite("-100200"));
        server.verify();
    }

    @Test
    void revoke_invite_returns_true_when_telegram_accepts() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/revokeChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("-100200"))
                .andExpect(jsonPath("$.invite_link").value("https://t.me/+abc"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"is_revoked\":true}}",
                        MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        assertTrue(channel.revokeInvite("-100200", "https://t.me/+abc"));
        server.verify();
    }

    @Test
    void revoke_invite_handles_http_errors_without_throwing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/revokeChatInviteLink"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        assertFalse(channel.revokeInvite("-100200", "https://t.me/+abc"));
        server.verify();
    }

    @Test
    void aCreateJoinRequestInviteFailureIsLoggedWithoutTheBotTokenAndFallsBack() {
        TelegramChannel channel = new TelegramChannel(TOKEN, failingClient());

        assertRedacted(() -> assertNull(channel.createJoinRequestInvite("-100200")));
    }

    @Test
    void aRevokeInviteFailureIsLoggedWithoutTheBotTokenAndReturnsFalse() {
        TelegramChannel channel = new TelegramChannel(TOKEN, failingClient());

        assertRedacted(() -> assertFalse(channel.revokeInvite("-100200", "https://t.me/+abc")));
    }

    @Test
    void unconfigured_or_invalid_calls_are_skipped() {
        TelegramChannel channel = new TelegramChannel();

        assertFalse(channel.isConfigured());
        channel.send("-100200", "hola");
        assertEquals(List.of(), channel.poll(0));
        assertNull(channel.exportInvite("123"));
        assertFalse(channel.revokeInvite("-100200", "https://t.me/+abc"));
        assertEquals(ChannelPost.Kind.SKIPPED, channel.sendDirect("123", "hola").kind());
    }

    @Test
    void sendDirect_posts_to_telegram_for_private_chat() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/bot" + TOKEN + "/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value("123456789"))
                .andExpect(jsonPath("$.text").value("hola 1:1"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        TelegramChannel channel = new TelegramChannel(TOKEN, builder.build());

        ChannelPost result = channel.sendDirect("123456789", "hola 1:1");

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void sendDirect_skips_when_chat_id_is_negative_or_invalid() {
        TelegramChannel channel = new TelegramChannel(TOKEN, RestClient.builder().build());

        assertEquals(ChannelPost.Kind.SKIPPED, channel.sendDirect("-100200", "hola").kind());
        assertEquals(ChannelPost.Kind.SKIPPED, channel.sendDirect("not-a-number", "hola").kind());
        assertEquals(ChannelPost.Kind.SKIPPED, channel.sendDirect(null, "hola").kind());
    }

    @Test
    void isPrivateChatId_validates_positive_numeric_ids() {
        assertTrue(TelegramChannel.isPrivateChatId("123"));
        assertTrue(TelegramChannel.isPrivateChatId("987654321"));
        assertFalse(TelegramChannel.isPrivateChatId("-100200"));
        assertFalse(TelegramChannel.isPrivateChatId("0"));
        assertFalse(TelegramChannel.isPrivateChatId("abc"));
        assertFalse(TelegramChannel.isPrivateChatId(null));
        assertFalse(TelegramChannel.isPrivateChatId("-1"));
    }

    private static RestClient failingClient() {
        return RestClient.builder().requestFactory((uri, method) -> {
            throw new IOException("timeout bot" + TOKEN);
        }).build();
    }

    private static void assertRedacted(final Runnable call) {
        Logger logger = (Logger) LoggerFactory.getLogger(TelegramChannel.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            call.run();
            String logged = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .reduce("", (left, right) -> left + "\n" + right);
            assertTrue(logged.contains("bot[REDACTED]"));
            assertFalse(logged.contains(TOKEN));
            assertFalse(logged.contains("AAAsecret_token"));
        } finally {
            logger.detachAppender(appender);
        }
    }
}
