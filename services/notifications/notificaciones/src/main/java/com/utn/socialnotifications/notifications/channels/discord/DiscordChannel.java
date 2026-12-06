package com.utn.socialnotifications.notifications.channels.discord;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.externalgroup.DiscordGuildChannelView;
import com.utn.socialnotifications.notifications.externalgroup.ExternalHttp;
import com.utn.socialnotifications.notifications.externalgroup.RetryAfter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Discord Bot REST: course channel posts, OAuth identify and personal DMs.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class DiscordChannel {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordChannel.class);

    /** Discord Bot REST User-Agent. Discord rejects calls without one. */
    private static final String USER_AGENT = "DiscordBot (tpi-notifications, 1.0)";

    /** Default Discord API host used when the client has no base URL. */
    public static final String DEFAULT_API_BASE_URL = "https://discord.com/api/v10";

    /** Guild text channel type. */
    private static final int CHANNEL_TYPE_GUILD_TEXT = 0;

    /** Guild announcement channel type. */
    private static final int CHANNEL_TYPE_GUILD_ANNOUNCEMENT = 5;

    /** Regex matching a valid numeric Discord snowflake. */
    private static final Pattern SNOWFLAKE_PATTERN = Pattern.compile("^[0-9]{1,24}$");

    /** HTTP client. */
    private final RestClient http;

    /** Bot token. Empty until the environment provides one. */
    private final String token;

    /** Bot REST base used to build absolute URIs in tests. */
    private final String apiBaseUrl;

    /** Discord application client id used for OAuth identify. */
    private final String clientId;

    /** Discord application client secret used for OAuth identify. */
    private final String clientSecret;

    /** JSON parser for guild channel lists. */
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Creates the channel. Invalid destinations are ignored.
     */
    public DiscordChannel() {
        this(ExternalHttp.client(null), "", DEFAULT_API_BASE_URL);
    }

    /**
     * Creates the channel with an existing client.
     *
     * @param client HTTP client.
     */
    public DiscordChannel(final RestClient client) {
        this(client, "", DEFAULT_API_BASE_URL);
    }

    /**
     * Creates the production channel from environment values.
     *
     * @param botToken bot token from the environment.
     * @param configuredApiBaseUrl Discord API base, or blank for the public v10 host.
     * @param configuredClientId Discord application client id.
     * @param configuredClientSecret Discord application client secret.
     */
    @Autowired
    public DiscordChannel(
            @Value("${app.channels.discord.bot-token:}") final String botToken,
            @Value("${app.channels.discord.api-base-url:https://discord.com/api/v10}")
            final String configuredApiBaseUrl,
            @Value("${app.channels.discord.client-id:}") final String configuredClientId,
            @Value("${app.channels.discord.client-secret:}") final String configuredClientSecret) {
        this(ExternalHttp.client(blankToDefault(configuredApiBaseUrl)), botToken,
                blankToDefault(configuredApiBaseUrl), configuredClientId, configuredClientSecret);
    }

    /**
     * Creates the channel with an existing client and bot token.
     *
     * @param client HTTP client.
     * @param botToken bot token.
     */
    public DiscordChannel(final RestClient client, final String botToken) {
        this(client, botToken, DEFAULT_API_BASE_URL);
    }

    /**
     * Creates the channel with an existing client, bot token and API base.
     *
     * @param client HTTP client.
     * @param botToken bot token.
     * @param configuredApiBaseUrl Discord API base used to build bot URIs.
     */
    public DiscordChannel(final RestClient client, final String botToken, final String configuredApiBaseUrl) {
        this(client, botToken, configuredApiBaseUrl, "", "");
    }

    /**
     * Creates the channel with bot and OAuth identify credentials.
     *
     * @param client HTTP client.
     * @param botToken bot token.
     * @param configuredApiBaseUrl Discord API base used to build bot URIs.
     * @param configuredClientId Discord application client id.
     * @param configuredClientSecret Discord application client secret.
     */
    public DiscordChannel(final RestClient client, final String botToken, final String configuredApiBaseUrl,
                          final String configuredClientId, final String configuredClientSecret) {
        this.http = client;
        this.token = botToken == null ? "" : botToken.trim();
        this.apiBaseUrl = blankToDefault(configuredApiBaseUrl);
        this.clientId = configuredClientId == null ? "" : configuredClientId.trim();
        this.clientSecret = configuredClientSecret == null ? "" : configuredClientSecret.trim();
    }

    /**
     * Reports whether a bot token is configured.
     *
     * @return true when bot REST calls can be signed.
     */
    public boolean isConfigured() {
        return http != null && !token.isBlank();
    }

    /**
     * Reports whether OAuth identify can exchange an authorization code.
     *
     * @return true when client id and secret are present.
     */
    public boolean isUserOAuthConfigured() {
        return http != null && !clientId.isBlank() && !clientSecret.isBlank();
    }

    /**
     * Posts one message to a guild channel with the faculty bot.
     *
     * @param channelId Discord channel snowflake.
     * @param body message text.
     * @return delivered on HTTP 200 or 204, retry on 429, failed otherwise. A 403 does not unlink
     *     the stored guild or channel.
     */
    public ChannelPost sendToChannel(final String channelId, final String body) {
        if (!isConfigured() || body == null || !isSnowflake(channelId)) {
            LOGGER.info("Discord bot send skipped. configured={} bodyLength={}",
                    isConfigured(), body == null ? 0 : body.length());
            return ChannelPost.skipped();
        }
        String json = "{\"content\":" + ExternalHttp.jsonString(body)
                + ",\"allowed_mentions\":{\"parse\":[]}}";
        String targetUri = botUri("/channels/" + channelId.trim() + "/messages");
        try {
            ResponseEntity<Void> response = http.post().uri(targetUri)
                    .header("Authorization", "Bot " + token)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .body(json).retrieve().toBodilessEntity();
            int status = response.getStatusCode().value();
            if (status == HttpStatus.OK.value() || status == HttpStatus.NO_CONTENT.value()) {
                return ChannelPost.delivered();
            }
            LOGGER.warn("Discord bot post failed with status {}", status);
            return ChannelPost.failed();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            LOGGER.warn("Discord bot post failed with status {}", status);
            if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
                return ChannelPost.retryAfter(RetryAfter.millis(ex));
            }
            return ChannelPost.failed();
        } catch (RuntimeException ex) {
            LOGGER.warn("Discord bot post failed for channel {}", channelId.trim());
            return ChannelPost.failed();
        }
    }

    /**
     * Exchanges an authorization code for an access token. Never logs the code, secret or token.
     *
     * @param code authorization code from Discord.
     * @param redirectUri the same user redirect URI used to issue the authorize URL.
     * @return the access token when Discord accepted the code.
     */
    public Optional<String> exchangeCode(final String code, final String redirectUri) {
        if (!isUserOAuthConfigured() || code == null || code.isBlank()
                || redirectUri == null || redirectUri.isBlank()) {
            return Optional.empty();
        }
        String form = "grant_type=authorization_code"
                + "&code=" + encodeForm(code.trim())
                + "&redirect_uri=" + encodeForm(redirectUri.trim())
                + "&client_id=" + encodeForm(clientId)
                + "&client_secret=" + encodeForm(clientSecret);
        try {
            String body = http.post()
                    .uri(botUri("/oauth2/token"))
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .body(form)
                    .retrieve()
                    .body(String.class);
            String accessToken = mapper.readTree(body == null ? "{}" : body).path("access_token").asText("");
            if (accessToken.isBlank()) {
                LOGGER.warn("Discord OAuth token exchange returned no access_token");
                return Optional.empty();
            }
            return Optional.of(accessToken);
        } catch (RestClientResponseException ex) {
            LOGGER.warn("Discord OAuth token exchange failed with status {}", ex.getStatusCode().value());
            return Optional.empty();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Discord OAuth token exchange failed");
            return Optional.empty();
        }
    }

    /**
     * Exchanges an authorization code obtained from the bot install flow for the verified Discord guild snowflake.
     * Never logs the code, secret or token.
     *
     * @param code authorization code from Discord.
     * @param redirectUri the bot redirect URI configured in Discord.
     * @return the verified guild snowflake when Discord accepted the code.
     */
    public Optional<String> exchangeBotCode(final String code, final String redirectUri) {
        if (!isUserOAuthConfigured() || code == null || code.isBlank()
                || redirectUri == null || redirectUri.isBlank()) {
            return Optional.empty();
        }
        String form = "grant_type=authorization_code"
                + "&code=" + encodeForm(code.trim())
                + "&redirect_uri=" + encodeForm(redirectUri.trim())
                + "&client_id=" + encodeForm(clientId)
                + "&client_secret=" + encodeForm(clientSecret);
        try {
            String body = http.post()
                    .uri(botUri("/oauth2/token"))
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .body(form)
                    .retrieve()
                    .body(String.class);
            JsonNode root = mapper.readTree(body == null ? "{}" : body);
            String guildId = root.path("guild").path("id").asText("");
            if (guildId.isBlank()) {
                guildId = root.path("guild_id").asText("");
            }
            if (!isSnowflake(guildId)) {
                LOGGER.warn("Discord bot OAuth token exchange returned no valid guild_id");
                return Optional.empty();
            }
            return Optional.of(guildId);
        } catch (RestClientResponseException ex) {
            LOGGER.warn("Discord bot token exchange failed with status {}", ex.getStatusCode().value());
            return Optional.empty();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Discord bot token exchange failed");
            return Optional.empty();
        }
    }

    /**
     * Reads the Discord user id for a bearer access token. Never logs the token.
     *
     * @param accessToken OAuth access token.
     * @return the snowflake when Discord returned one.
     */
    public Optional<String> fetchUserId(final String accessToken) {
        if (http == null || accessToken == null || accessToken.isBlank()) {
            return Optional.empty();
        }
        try {
            String body = http.get()
                    .uri(botUri("/users/@me"))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("User-Agent", USER_AGENT)
                    .retrieve()
                    .body(String.class);
            String id = mapper.readTree(body == null ? "{}" : body).path("id").asText("");
            if (!isSnowflake(id)) {
                LOGGER.warn("Discord user profile returned no valid snowflake");
                return Optional.empty();
            }
            return Optional.of(id);
        } catch (RestClientResponseException ex) {
            LOGGER.warn("Discord user profile failed with status {}", ex.getStatusCode().value());
            return Optional.empty();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Discord user profile failed");
            return Optional.empty();
        }
    }

    /**
     * Opens or retrieves a private DM channel with a user.
     *
     * @param discordUserId Discord user snowflake.
     * @return the DM channel snowflake, or empty when Discord refused (for example, privacy settings).
     */
    public Optional<String> createDm(final String discordUserId) {
        if (!isConfigured() || !isSnowflake(discordUserId)) {
            return Optional.empty();
        }
        String json = "{\"recipient_id\":\"" + discordUserId.trim() + "\"}";
        try {
            String body = http.post()
                    .uri(botUri("/users/@me/channels"))
                    .header("Authorization", "Bot " + token)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .body(json)
                    .retrieve()
                    .body(String.class);
            String channelId = mapper.readTree(body == null ? "{}" : body).path("id").asText("");
            if (!isSnowflake(channelId)) {
                LOGGER.warn("Discord create DM returned no channel id");
                return Optional.empty();
            }
            return Optional.of(channelId);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == HttpStatus.FORBIDDEN.value()) {
                LOGGER.warn("Discord create DM forbidden with status {}", status);
            } else {
                LOGGER.warn("Discord create DM failed with status {}", status);
            }
            return Optional.empty();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Discord create DM failed");
            return Optional.empty();
        }
    }

    /**
     * Lists text and announcement channels the bot can see in a guild.
     *
     * @param guildId Discord guild snowflake.
     * @return the channels when Discord accepted the call, empty when it refused or the bot is
     *     not configured.
     */
    public Optional<List<DiscordGuildChannelView>> listTextChannels(final String guildId) {
        if (!isConfigured() || !isSnowflake(guildId)) {
            return Optional.empty();
        }
        try {
            String body = http.get()
                    .uri(botUri("/guilds/" + guildId.trim() + "/channels"))
                    .header("Authorization", "Bot " + token)
                    .header("User-Agent", USER_AGENT)
                    .retrieve()
                    .body(String.class);
            return Optional.of(parseTextChannels(body));
        } catch (RestClientResponseException ex) {
            LOGGER.warn("Discord list channels failed with status {}", ex.getStatusCode().value());
            return Optional.empty();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Discord list channels failed");
            return Optional.empty();
        }
    }

    /**
     * Accepts a Discord snowflake.
     *
     * @param value candidate id.
     * @return true when the value is numeric and at most 24 digits.
     */
    public static boolean isSnowflake(final String value) {
        return value != null && SNOWFLAKE_PATTERN.matcher(value.trim()).matches();
    }

    private String botUri(final String path) {
        return apiBaseUrl + path;
    }

    private List<DiscordGuildChannelView> parseTextChannels(final String body) throws JsonProcessingException {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode root = mapper.readTree(body);
        if (!root.isArray()) {
            return List.of();
        }
        List<DiscordGuildChannelView> channels = new ArrayList<>();
        for (JsonNode node : root) {
            int type = node.path("type").asInt(-1);
            if (type != CHANNEL_TYPE_GUILD_TEXT && type != CHANNEL_TYPE_GUILD_ANNOUNCEMENT) {
                continue;
            }
            String id = node.path("id").asText("");
            String name = node.path("name").asText("");
            if (isSnowflake(id) && !name.isBlank()) {
                channels.add(new DiscordGuildChannelView(id, name, type));
            }
        }
        return List.copyOf(channels);
    }

    private static String encodeForm(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String blankToDefault(final String configured) {
        if (configured == null || configured.isBlank()) {
            return DEFAULT_API_BASE_URL;
        }
        return configured.trim().replaceAll("/$", "");
    }

}
