package com.utn.socialnotifications.notifications.channels.discord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.externalgroup.DiscordGuildChannelView;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** How the Discord channel reads every answer it does not expect: it never throws, it says "no". */
class DiscordChannelErrorsTest {

    private static final String API = "https://discord.test/api";
    private static final String CHANNEL = "222222222222222222";
    private static final String GUILD = "333333333333333333";
    private static final String USER = "444444444444444444";

    private MockRestServiceServer server;
    private DiscordChannel discord;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        discord = new DiscordChannel(builder.build(), "bot-token", API + "/", "client", "secret");
    }

    @Test
    void aRateLimitedPostIsRetriedAfterTheHint() {
        final HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", "2");
        server.expect(requestTo(API + "/channels/" + CHANNEL + "/messages"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers));

        assertThat(discord.sendToChannel(CHANNEL, "aviso")).isEqualTo(ChannelPost.retryAfter(2000L));
    }

    @Test
    void aRefusedAnUnexpectedOrALostPostFails() {
        server.expect(requestTo(API + "/channels/" + CHANNEL + "/messages")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(API + "/channels/" + CHANNEL + "/messages")).andRespond(withStatus(HttpStatus.ACCEPTED));
        server.expect(requestTo(API + "/channels/" + CHANNEL + "/messages"))
                .andRespond(withException(new IOException("reset")));

        assertThat(discord.sendToChannel(CHANNEL, "aviso")).isEqualTo(ChannelPost.failed());
        assertThat(discord.sendToChannel(CHANNEL, "aviso")).isEqualTo(ChannelPost.failed());
        assertThat(discord.sendToChannel(CHANNEL, "aviso")).isEqualTo(ChannelPost.failed());
    }

    @Test
    void aUserCodeIsExchangedForItsToken() {
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{\"access_token\":\"tok\"}"));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{}"));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("not json"));

        assertThat(discord.exchangeCode(" code ", "https://app/cb")).contains("tok");
        assertThat(discord.exchangeCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeCode(" ", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeCode("code", null)).isEmpty();
        server.verify();
    }

    @Test
    void aBotCodeNamesTheGuildItWasAddedTo() {
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{\"guild\":{\"id\":\"" + GUILD + "\"}}"));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{\"guild_id\":\"" + GUILD + "\"}"));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{\"guild_id\":\"abc\"}"));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(API + "/oauth2/token")).andRespond(json("{"));

        assertThat(discord.exchangeBotCode("code", "https://app/cb")).contains(GUILD);
        assertThat(discord.exchangeBotCode("code", "https://app/cb")).contains(GUILD);
        assertThat(discord.exchangeBotCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeBotCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeBotCode("code", "https://app/cb")).isEmpty();
        assertThat(discord.exchangeBotCode(null, "https://app/cb")).isEmpty();
        assertThat(new DiscordChannel(RestClient.create(), "bot").exchangeBotCode("code", "https://app/cb")).isEmpty();
        server.verify();
    }

    @Test
    void theUserIdComesFromTheProfile() {
        server.expect(requestTo(API + "/users/@me")).andRespond(json("{\"id\":\"" + USER + "\"}"));
        server.expect(requestTo(API + "/users/@me")).andRespond(json("{\"id\":\"me\"}"));
        server.expect(requestTo(API + "/users/@me")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(API + "/users/@me")).andRespond(json("["));

        assertThat(discord.fetchUserId("tok")).contains(USER);
        assertThat(discord.fetchUserId("tok")).isEmpty();
        assertThat(discord.fetchUserId("tok")).isEmpty();
        assertThat(discord.fetchUserId("tok")).isEmpty();
        assertThat(discord.fetchUserId(" ")).isEmpty();
        server.verify();
    }

    @Test
    void aDirectMessageChannelIsOpenedWhenDiscordAllowsIt() {
        server.expect(requestTo(API + "/users/@me/channels")).andRespond(json("{\"id\":\"" + CHANNEL + "\"}"));
        server.expect(requestTo(API + "/users/@me/channels")).andRespond(json("{}"));
        server.expect(requestTo(API + "/users/@me/channels")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(API + "/users/@me/channels")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        server.expect(requestTo(API + "/users/@me/channels")).andRespond(json("}"));

        assertThat(discord.createDm(USER)).contains(CHANNEL);
        assertThat(discord.createDm(USER)).isEmpty();
        assertThat(discord.createDm(USER)).isEmpty();
        assertThat(discord.createDm(USER)).isEmpty();
        assertThat(discord.createDm(USER)).isEmpty();
        assertThat(discord.createDm("not-a-snowflake")).isEmpty();
        server.verify();
    }

    @Test
    void onlyNamedTextAndAnnouncementChannelsAreListed() {
        server.expect(requestTo(API + "/guilds/" + GUILD + "/channels")).andRespond(json("["
                + "{\"id\":\"1\",\"name\":\"general\",\"type\":0},"
                + "{\"id\":\"2\",\"name\":\"avisos\",\"type\":5},"
                + "{\"id\":\"3\",\"name\":\"voz\",\"type\":2},"
                + "{\"id\":\"4\",\"name\":\"\",\"type\":0},"
                + "{\"id\":\"x\",\"name\":\"raro\",\"type\":0}]"));
        server.expect(requestTo(API + "/guilds/" + GUILD + "/channels")).andRespond(json("{}"));
        server.expect(requestTo(API + "/guilds/" + GUILD + "/channels")).andRespond(json(""));
        server.expect(requestTo(API + "/guilds/" + GUILD + "/channels")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(API + "/guilds/" + GUILD + "/channels")).andRespond(json("[{"));

        assertThat(discord.listTextChannels(GUILD)).hasValueSatisfying(channels -> assertThat(channels)
                .extracting(DiscordGuildChannelView::name).containsExactly("general", "avisos"));
        assertThat(discord.listTextChannels(GUILD)).hasValueSatisfying(channels -> assertThat(channels).isEmpty());
        assertThat(discord.listTextChannels(GUILD)).hasValueSatisfying(channels -> assertThat(channels).isEmpty());
        assertThat(discord.listTextChannels(GUILD)).isEmpty();
        assertThat(discord.listTextChannels(GUILD)).isEmpty();
        assertThat(discord.listTextChannels("guild")).isEmpty();
        server.verify();
    }

    @Test
    void withoutABotTokenOrOAuthClientItIsNotConfigured() {
        final DiscordChannel bare = new DiscordChannel(RestClient.create(), " ", null, null, null);

        assertThat(bare.isConfigured()).isFalse();
        assertThat(bare.isUserOAuthConfigured()).isFalse();
        assertThat(discord.isConfigured()).isTrue();
        assertThat(discord.isUserOAuthConfigured()).isTrue();
        assertThat(new DiscordChannel("bot", " ", "id", "secret").isConfigured()).isTrue();
        assertThat(DiscordChannel.isSnowflake(null)).isFalse();
    }

    private static org.springframework.test.web.client.ResponseCreator json(final String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
