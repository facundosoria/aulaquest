package com.utn.socialnotifications.notifications.channels.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.utn.socialnotifications.notifications.channels.ChannelPost;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

/** What Telegram's refusals and odd answers turn into. */
class TelegramChannelErrorsTest {

    private static final String BASE = "https://tg.test";
    private static final String TOKEN = "123:abc";
    private static final String SEND = BASE + "/bot" + TOKEN + "/sendMessage";
    private static final String GROUP = "-1001234";

    private MockRestServiceServer server;
    private TelegramChannel telegram;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        telegram = new TelegramChannel(TOKEN, builder.build());
    }

    @Test
    void aDirectMessageIsBlockedThrottledRejectedOrLost() {
        server.expect(requestTo(SEND)).andRespond(json("{\"ok\":false}"));
        server.expect(requestTo(SEND)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(SEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .body("{\"parameters\":{\"retry_after\":4}}"));
        server.expect(requestTo(SEND)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        server.expect(requestTo(SEND)).andRespond(json("not json"));

        assertThat(telegram.sendDirect("42", "hola")).isEqualTo(ChannelPost.failed());
        assertThat(telegram.sendDirect("42", "hola")).isEqualTo(ChannelPost.blocked());
        assertThat(telegram.sendDirect("42", "hola")).isEqualTo(ChannelPost.retryAfter(4000L));
        assertThat(telegram.sendDirect("42", "hola")).isEqualTo(ChannelPost.failed());
        assertThat(telegram.sendDirect("42", "hola")).isEqualTo(ChannelPost.failed());
        server.verify();
    }

    @Test
    void aGroupPostThatIsRefusedFails() {
        server.expect(requestTo(SEND)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThat(telegram.send(GROUP, "hola", null)).isEqualTo(ChannelPost.failed());
    }

    @Test
    void aChatIdTooLargeForALongIsNotPrivate() {
        assertThat(TelegramChannel.isPrivateChatId("99999999999999999999")).isFalse();
        assertThat(TelegramChannel.isPrivateChatId("0")).isFalse();
    }

    @Test
    void aJoinRequestInviteFallsBackToTheExportedOne() {
        final String create = BASE + "/bot" + TOKEN + "/createChatInviteLink";
        final String export = BASE + "/bot" + TOKEN + "/exportChatInviteLink";
        server.expect(requestTo(create)).andRespond(json("{\"ok\":true,\"result\":{\"invite_link\":\" \"}}"));
        server.expect(requestTo(export)).andRespond(json("{\"ok\":true,\"result\":\"https://t.me/+a\"}"));
        server.expect(requestTo(create)).andRespond(withException(new IOException("reset")));
        server.expect(requestTo(export)).andRespond(json("{\"ok\":false}"));

        assertThat(telegram.createJoinRequestInvite(GROUP)).isEqualTo("https://t.me/+a");
        assertThat(telegram.createJoinRequestInvite(GROUP)).isNull();
        assertThat(telegram.createJoinRequestInvite("42")).isNull();
        server.verify();
    }

    @Test
    void anEmptyOrOddUpdateListReadsAsNothing() {
        final String updates = BASE + "/bot" + TOKEN + "/getUpdates?timeout=0&offset=7";
        server.expect(requestTo(updates)).andRespond(json(""));
        server.expect(requestTo(updates)).andRespond(json("{\"ok\":true,\"result\":{}}"));
        server.expect(requestTo(updates)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(telegram.poll(7)).isEmpty();
        assertThat(telegram.poll(7)).isEmpty();
        assertThat(telegram.poll(7)).isEmpty();
        server.verify();
    }

    @Test
    void aFailureWithoutAMessageIsNamedByItsType() {
        final String revoke = BASE + "/bot" + TOKEN + "/revokeChatInviteLink";
        server.expect(requestTo(revoke)).andRespond(withException(new IOException()));

        assertThat(telegram.revokeInvite(GROUP, "https://t.me/+a")).isFalse();
        server.verify();
    }

    private static ResponseCreator json(final String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
