package com.utn.socialnotifications.notifications.channels.discord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.externalgroup.DiscordGuildChannelView;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class DiscordChannelTest {

    @Test
    void sendToChannelPostsWithTheBotToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/channels/222222222222222222/messages"))
                .andExpect(header("Authorization", "Bot bot-token"))
                .andExpect(jsonPath("$.content").value("aviso"))
                .andExpect(jsonPath("$.allowed_mentions.parse").isEmpty())
                .andRespond(withNoContent());

        ChannelPost result = new DiscordChannel(builder.build(), "bot-token")
                .sendToChannel("222222222222222222", "aviso");

        assertEquals(ChannelPost.Kind.DELIVERED, result.kind());
        server.verify();
    }

    @Test
    void sendToChannelIsSkippedWithoutABotToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        ChannelPost result = new DiscordChannel(builder.build()).sendToChannel("222222222222222222", "aviso");

        assertEquals(ChannelPost.Kind.SKIPPED, result.kind());
        server.verify();
    }

    @Test
    void listTextChannelsKeepsOnlyTextAndAnnouncement() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/guilds/111111111111111111/channels"))
                .andExpect(header("Authorization", "Bot bot-token"))
                .andRespond(withSuccess("""
                        [
                          {"id":"222222222222222222","name":"avisos","type":0},
                          {"id":"333333333333333333","name":"voz","type":2},
                          {"id":"444444444444444444","name":"novedades","type":5}
                        ]
                        """, org.springframework.http.MediaType.APPLICATION_JSON));

        Optional<List<DiscordGuildChannelView>> channels = new DiscordChannel(builder.build(), "bot-token")
                .listTextChannels("111111111111111111");

        assertTrue(channels.isPresent());
        assertEquals(2, channels.get().size());
        assertEquals("avisos", channels.get().get(0).name());
        assertEquals("novedades", channels.get().get(1).name());
        server.verify();
    }

    @Test
    void exchangeCodePostsFormAndDoesNotLogSecrets() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/oauth2/token"))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("grant_type=authorization_code"),
                        org.hamcrest.Matchers.containsString("code=one-time-code"),
                        org.hamcrest.Matchers.containsString("client_secret=super-secret"))))
                .andRespond(withSuccess("{\"access_token\":\"tok-abc\"}",
                        org.springframework.http.MediaType.APPLICATION_JSON));
        Logger logger = (Logger) LoggerFactory.getLogger(DiscordChannel.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            Optional<String> token = new DiscordChannel(builder.build(), "bot-token",
                    DiscordChannel.DEFAULT_API_BASE_URL, "client-id", "super-secret")
                    .exchangeCode("one-time-code", "https://app.example/discord/user");

            assertTrue(token.isPresent());
            assertEquals("tok-abc", token.get());
            assertTrue(appender.list.stream().noneMatch(event ->
                    event.getFormattedMessage().contains("super-secret")
                            || event.getFormattedMessage().contains("one-time-code")
                            || event.getFormattedMessage().contains("tok-abc")));
            server.verify();
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void fetchUserIdReadsSnowflakeFromMe() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/users/@me"))
                .andExpect(header("Authorization", "Bearer access-token"))
                .andRespond(withSuccess("{\"id\":\"111111111111111111\",\"username\":\"ana\"}",
                        org.springframework.http.MediaType.APPLICATION_JSON));

        Optional<String> userId = new DiscordChannel(builder.build(), "bot-token")
                .fetchUserId("access-token");

        assertTrue(userId.isPresent());
        assertEquals("111111111111111111", userId.get());
        server.verify();
    }

    @Test
    void createDmReturnsChannelId() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/users/@me/channels"))
                .andExpect(header("Authorization", "Bot bot-token"))
                .andExpect(jsonPath("$.recipient_id").value("111111111111111111"))
                .andRespond(withSuccess("{\"id\":\"222222222222222222\"}",
                        org.springframework.http.MediaType.APPLICATION_JSON));

        Optional<String> channelId = new DiscordChannel(builder.build(), "bot-token")
                .createDm("111111111111111111");

        assertTrue(channelId.isPresent());
        assertEquals("222222222222222222", channelId.get());
        server.verify();
    }

    @Test
    void createDmForbiddenReturnsEmptyAndDoesNotLogTheToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/users/@me/channels"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.FORBIDDEN));
        Logger logger = (Logger) LoggerFactory.getLogger(DiscordChannel.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            Optional<String> channelId = new DiscordChannel(builder.build(), "bot-token")
                    .createDm("111111111111111111");

            assertTrue(channelId.isEmpty());
            assertEquals(1, appender.list.size());
            assertFalse(appender.list.get(0).getFormattedMessage().contains("bot-token"));
            server.verify();
        } finally {
            logger.detachAppender(appender);
        }
    }
    @Test
    void exchangeBotCodeReturnsGuildIdFromResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://discord.com/api/v10/oauth2/token"))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("grant_type=authorization_code"),
                        org.hamcrest.Matchers.containsString("code=bot-auth-code"),
                        org.hamcrest.Matchers.containsString("redirect_uri=https%3A%2F%2Fapp.example%2Fdiscord%2Fbot"),
                        org.hamcrest.Matchers.containsString("client_id=client-id"),
                        org.hamcrest.Matchers.containsString("client_secret=super-secret"))))
                .andRespond(withSuccess("""
                        {
                          "access_token": "bot-access-token",
                          "guild": {
                            "id": "999999999999999999",
                            "name": "Curso Servidor"
                          }
                        }
                        """, org.springframework.http.MediaType.APPLICATION_JSON));

        Optional<String> guildId = new DiscordChannel(builder.build(), "bot-token",
                DiscordChannel.DEFAULT_API_BASE_URL, "client-id", "super-secret")
                .exchangeBotCode("bot-auth-code", "https://app.example/discord/bot");

        assertTrue(guildId.isPresent());
        assertEquals("999999999999999999", guildId.get());
        server.verify();
    }
}
