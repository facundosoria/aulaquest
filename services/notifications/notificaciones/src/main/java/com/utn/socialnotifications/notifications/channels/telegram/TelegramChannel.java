package com.utn.socialnotifications.notifications.channels.telegram;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.externalgroup.CourseExternalGroupService;
import com.utn.socialnotifications.notifications.externalgroup.ExternalHttp;
import com.utn.socialnotifications.notifications.externalgroup.RetryAfter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Telegram Bot API. Without a token the calls are logged and skipped.
 */
@Component
public class TelegramChannel {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TelegramChannel.class);

    /** Characters of a redacted error kept in the logs. */
    private static final int MAX_ERROR_TEXT = 500;

    /** Start command sent when a professor adds the bot with a bind code. */
    private static final Pattern START = Pattern.compile("^/start(?:@\\w+)?(?:\\s+([A-Za-z0-9_-]{1,64}))?$");

    /** Maximum error text length for log redaction. */
    private static final int MAX_ERROR_TEXT_LENGTH = 500;

    /** Bot token. Empty until the environment provides one. */
    private final String token;

    /** HTTP client. Null in the no-token constructor used by scaffold tests. */
    private final RestClient http;

    /** JSON parser for getUpdates. */
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Scaffold constructor. Does not call Telegram.
     */
    public TelegramChannel() {
        this.token = "";
        this.http = null;
    }

    /**
     * Creates the channel with the configured token.
     *
     * @param botToken bot token from the environment.
     */
    @Autowired
    public TelegramChannel(@Value("${app.channels.telegram.bot-token:}") final String botToken) {
        this(botToken, ExternalHttp.client("https://api.telegram.org"));
    }

    /**
     * Creates a TelegramChannel with a custom HTTP client, primarily for testing.
     *
     * @param botToken bot token.
     * @param client custom HTTP client.
     */
    public TelegramChannel(final String botToken, final RestClient client) {
        this.token = botToken == null ? "" : botToken.trim();
        this.http = client;
    }

    /**
     * Reports whether a token is configured.
     *
     * @return true when calls can reach the Bot API.
     */
    public boolean isConfigured() {
        return http != null && !token.isBlank();
    }

    /**
     * Posts one message into a group.
     *
     * @param destination Telegram chat id.
     * @param body message text.
     * @return delivered on HTTP 200, retry on 429, blocked on 403.
     */
    public ChannelPost send(final String destination, final String body) {
        return send(destination, body, null);
    }

    /**
     * Posts one message directly into a private user chat.
     *
     * @param privateChatId Telegram private chat id.
     * @param body message text.
     * @return delivered on HTTP 200, retry on 429, blocked on 403.
     */
    public ChannelPost sendDirect(final String privateChatId, final String body) {
        if (!isConfigured() || !isPrivateChatId(privateChatId) || body == null) {
            LOGGER.info("Telegram sendDirect skipped. configured={} bodyLength={}",
                    isConfigured(), body == null ? 0 : body.length());
            return ChannelPost.skipped();
        }
        try {
            String payload = "{\"chat_id\":\"" + privateChatId + "\",\"text\":"
                    + ExternalHttp.jsonString(body) + "}";
            String response = post("/bot" + token + "/sendMessage", payload);
            JsonNode root = mapper.readTree(response);
            if (root.path("ok").asBoolean(false)) {
                return ChannelPost.delivered();
            }
            LOGGER.warn("Telegram sendDirect failed: rejected");
            return ChannelPost.failed();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            LOGGER.warn("Telegram sendDirect failed: {}", redact(ex));
            if (status == HttpStatus.FORBIDDEN.value()) {
                return ChannelPost.blocked();
            }
            if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
                return ChannelPost.retryAfter(RetryAfter.millis(ex));
            }
            return ChannelPost.failed();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram sendDirect failed: {}", redact(ex));
            return ChannelPost.failed();
        }
    }

    /**
     * Posts one message into a group, optionally targeting a topic thread.
     *
     * @param destination Telegram chat id.
     * @param body message text.
     * @param messageThreadId topic/thread identifier, or null.
     * @return delivered on HTTP 200, retry on 429, blocked on 403.
     */
    public ChannelPost send(final String destination, final String body, final Long messageThreadId) {
        if (!isConfigured() || !CourseExternalGroupService.isGroupChatId(destination) || body == null) {
            LOGGER.info("Telegram send skipped. configured={} bodyLength={}",
                    isConfigured(), body == null ? 0 : body.length());
            return ChannelPost.skipped();
        }
        try {
            String payload;
            if (messageThreadId != null && messageThreadId > 0) {
                payload = "{\"chat_id\":\"" + destination + "\",\"message_thread_id\":" + messageThreadId
                        + ",\"text\":" + ExternalHttp.jsonString(body) + "}";
            } else {
                payload = "{\"chat_id\":\"" + destination + "\",\"text\":" + ExternalHttp.jsonString(body) + "}";
            }
            String response = post("/bot" + token + "/sendMessage", payload);
            JsonNode root = mapper.readTree(response);
            if (root.path("ok").asBoolean(false)) {
                return ChannelPost.delivered();
            }
            LOGGER.warn("Telegram send failed: rejected");
            return ChannelPost.failed();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            LOGGER.warn("Telegram send failed: {}", redact(ex));
            if (status == HttpStatus.FORBIDDEN.value()) {
                return ChannelPost.blocked();
            }
            if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
                return ChannelPost.retryAfter(RetryAfter.millis(ex));
            }
            return ChannelPost.failed();
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram send failed: {}", redact(ex));
            return ChannelPost.failed();
        }
    }

    /**
     * Accepts a Telegram private chat id, which is a positive integer.
     *
     * @param chatId candidate chat id.
     * @return true when the value is a positive numeric string.
     */
    public static boolean isPrivateChatId(final String chatId) {
        if (chatId == null || !chatId.matches("\\d+")) {
            return false;
        }
        try {
            return Long.parseLong(chatId) > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * Reads updates since the given offset.
     *
     * @param offset next update id, or 0 to start.
     * @return updates that carry a startgroup code. Empty when the call fails.
     */
    public List<TelegramUpdate> poll(final long offset) {
        if (!isConfigured()) {
            return List.of();
        }
        try {
            String body = http.get()
                    .uri("/bot" + token + "/getUpdates?timeout=0&offset=" + offset)
                    .retrieve()
                    .body(String.class);
            return parse(body);
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram getUpdates failed: {}", redact(ex));
            return List.of();
        }
    }

    /**
     * Asks Telegram for an invite to a group the bot administers.
     *
     * @param chatId group chat id.
     * @return the invite, or null when Telegram refuses.
     */
    public String exportInvite(final String chatId) {
        if (!isConfigured() || !CourseExternalGroupService.isGroupChatId(chatId)) {
            return null;
        }
        try {
            String body = post("/bot" + token + "/exportChatInviteLink", "{\"chat_id\":\"" + chatId + "\"}");
            JsonNode root = mapper.readTree(body);
            return root.path("ok").asBoolean(false) ? root.path("result").asText(null) : null;
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram exportChatInviteLink failed: {}", redact(ex));
            return null;
        }
    }

    /**
     * Creates an invite link with join request approval enabled.
     * Falls back to exportInvite if creation returns null or fails.
     *
     * @param chatId group chat id.
     * @return the invite link, or fallback invite, or null when Telegram refuses.
     */
    public String createJoinRequestInvite(final String chatId) {
        if (!isConfigured() || !CourseExternalGroupService.isGroupChatId(chatId)) {
            return null;
        }
        try {
            String payload = "{\"chat_id\":\"" + chatId + "\",\"creates_join_request\":true}";
            String body = post("/bot" + token + "/createChatInviteLink", payload);
            JsonNode root = mapper.readTree(body);
            if (root.path("ok").asBoolean(false)) {
                String invite = root.path("result").path("invite_link").asText(null);
                if (invite != null && !invite.isBlank()) {
                    return invite;
                }
            }
            LOGGER.warn("Telegram createChatInviteLink returned no invite_link, falling back to exportInvite");
            return exportInvite(chatId);
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram createChatInviteLink failed, falling back to exportInvite: {}", redact(ex));
            return exportInvite(chatId);
        }
    }

    /**
     * Revokes an existing Telegram invite link.
     *
     * @param chatId group chat id.
     * @param inviteLink the invite link to revoke.
     * @return true when revoked successfully, false otherwise.
     */
    public boolean revokeInvite(final String chatId, final String inviteLink) {
        if (!isConfigured() || !CourseExternalGroupService.isGroupChatId(chatId)
                || inviteLink == null || inviteLink.isBlank()) {
            return false;
        }
        try {
            String payload = "{\"chat_id\":\"" + chatId + "\",\"invite_link\":\"" + inviteLink + "\"}";
            String body = post("/bot" + token + "/revokeChatInviteLink", payload);
            JsonNode root = mapper.readTree(body);
            return root.path("ok").asBoolean(false);
        } catch (JsonProcessingException | RuntimeException ex) {
            LOGGER.warn("Telegram revokeChatInviteLink failed: {}", redact(ex));
            return false;
        }
    }

    private String post(final String path, final String json) {
        return http.post().uri(path).header("Content-Type", "application/json")
                .body(json).retrieve().body(String.class);
    }

    private List<TelegramUpdate> parse(final String body) throws JsonProcessingException {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode result = mapper.readTree(body).path("result");
        List<TelegramUpdate> updates = new ArrayList<>();
        if (!result.isArray()) {
            return updates;
        }
        for (JsonNode node : result) {
            long updateId = node.path("update_id").asLong();
            JsonNode message = node.path("message");
            String text = message.path("text").asText("");
            Matcher matcher = START.matcher(text.trim());
            String chatId = message.path("chat").path("id").asText("");
            String migratedTo = message.path("migrate_to_chat_id").asText("");
            if (!migratedTo.isEmpty() && CourseExternalGroupService.isGroupChatId(chatId)) {
                updates.add(new TelegramUpdate(updateId, null, chatId, migratedTo));
            } else if (matcher.matches() && matcher.group(1) != null
                    && (CourseExternalGroupService.isGroupChatId(chatId) || isPrivateChatId(chatId))) {
                updates.add(new TelegramUpdate(updateId, matcher.group(1), chatId));
            } else if (matcher.matches() && isPrivateChatId(chatId)) {
                updates.add(new TelegramUpdate(updateId, "", chatId));
            } else {
                updates.add(new TelegramUpdate(updateId, null, null));
            }
        }
        return updates;
    }

    private static String redact(final Throwable error) {
        StringBuilder text = new StringBuilder();
        Throwable current = error;
        while (current != null && text.length() < MAX_ERROR_TEXT) {
            if (current.getMessage() != null) {
                if (!text.isEmpty()) {
                    text.append(' ');
                }
                text.append(current.getMessage());
            }
            current = current.getCause();
        }
        if (text.isEmpty()) {
            return error.getClass().getSimpleName();
        }
        return text.toString().replaceAll("bot[0-9]+:[A-Za-z0-9_-]+", "bot[REDACTED]");
    }

    /**
     * One getUpdates row.
     *
     * @param updateId Telegram update id.
     * @param code start code, or null when the update is not a bind.
     * @param chatId chat the update came from, or null when it is neither a bind nor a migration.
     * @param migrateToChatId new id of a group upgraded to a supergroup, or null.
     */
    public record TelegramUpdate(long updateId, String code, String chatId, String migrateToChatId) {

        /**
         * A bind, or an update to skip, with no migration.
         *
         * @param id Telegram update id.
         * @param startCode start code, or null.
         * @param chat chat id, or null.
         */
        public TelegramUpdate(final long id, final String startCode, final String chat) {
            this(id, startCode, chat, null);
        }
    }
}
