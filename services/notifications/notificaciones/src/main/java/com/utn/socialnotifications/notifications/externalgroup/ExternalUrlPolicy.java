package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.net.URI;
import java.util.Locale;
import java.util.Map;

/**
 * Accepts only the external links this service is allowed to call or show.
 */
public final class ExternalUrlPolicy {

    /** Scheme every stored URL must use. */
    private static final String REQUIRED_SCHEME = "https";

    /** Discord host that serves webhooks and /invite links. */
    private static final String DISCORD_HOST = "discord.com";

    /** Older Discord host that still serves webhooks. */
    private static final String DISCORD_APP_HOST = "discordapp.com";

    /** Short host of a Discord invite. */
    private static final String DISCORD_INVITE_HOST = "discord.gg";

    /** Host of a Telegram invite. */
    private static final String TELEGRAM_HOST = "t.me";

    /** JSON field of the Telegram invite in the professor edit. */
    private static final String TELEGRAM_INVITE_FIELD = "telegram_invite_url";

    /** JSON field of the Discord invite in the professor edit. */
    private static final String DISCORD_INVITE_FIELD = "discord_invite_url";

    /** JSON field of the Discord webhook in the professor edit. */
    private static final String DISCORD_WEBHOOK_FIELD = "discord_webhook_url";

    private ExternalUrlPolicy() {
        // Utility class.
    }

    /**
     * Accepts a Discord incoming-webhook URL.
     *
     * @param raw candidate URL.
     * @return true when the host and path are a Discord webhook.
     */
    public static boolean isDiscordWebhook(final String raw) {
        URI uri = https(raw);
        if (uri == null) {
            return false;
        }
        String host = host(uri);
        if (!DISCORD_HOST.equals(host) && !DISCORD_APP_HOST.equals(host)) {
            return false;
        }
        String path = uri.getPath();
        return path != null && path.matches("/api/webhooks/[^/]+/[^/]+/?");
    }

    /**
     * Accepts a Telegram invite.
     *
     * @param raw candidate URL.
     * @return true when the host is t.me and the path names a group.
     */
    public static boolean isTelegramInvite(final String raw) {
        URI uri = https(raw);
        if (uri == null || !TELEGRAM_HOST.equals(host(uri))) {
            return false;
        }
        return hasCode(uri.getPath());
    }

    /**
     * Accepts a Discord invite.
     *
     * @param raw candidate URL.
     * @return true for discord.gg or discord.com/invite.
     */
    public static boolean isDiscordInvite(final String raw) {
        URI uri = https(raw);
        if (uri == null) {
            return false;
        }
        String host = host(uri);
        if (DISCORD_INVITE_HOST.equals(host)) {
            return hasCode(uri.getPath());
        }
        if (!DISCORD_HOST.equals(host)) {
            return false;
        }
        String path = uri.getPath();
        return path != null && path.matches("/invite/[^/]+/?");
    }

    /**
     * Requires a Discord webhook and rejects anything else.
     *
     * @param raw candidate URL.
     * @return the same URL when it is allowed.
     */
    public static String requireDiscordWebhook(final String raw) {
        rejectIfTooLong(raw, DISCORD_WEBHOOK_FIELD);
        if (!isDiscordWebhook(raw)) {
            throw notAllowed(DISCORD_WEBHOOK_FIELD, "Discord webhook URL is not allowed.");
        }
        return raw.trim();
    }

    /**
     * Requires a Telegram invite and rejects anything else.
     *
     * @param raw candidate URL.
     * @return the same URL when it is allowed.
     */
    public static String requireTelegramInvite(final String raw) {
        rejectIfTooLong(raw, TELEGRAM_INVITE_FIELD);
        if (!isTelegramInvite(raw)) {
            throw notAllowed(TELEGRAM_INVITE_FIELD, "Telegram invite URL is not allowed.");
        }
        return raw.trim();
    }

    /**
     * Requires a Discord invite and rejects anything else.
     *
     * @param raw candidate URL.
     * @return the same URL when it is allowed.
     */
    public static String requireDiscordInvite(final String raw) {
        rejectIfTooLong(raw, DISCORD_INVITE_FIELD);
        if (!isDiscordInvite(raw)) {
            throw notAllowed(DISCORD_INVITE_FIELD, "Discord invite URL is not allowed.");
        }
        return raw.trim();
    }

    private static void rejectIfTooLong(final String raw, final String field) {
        if (raw != null && raw.trim().length() > CourseExternalGroup.URL_LENGTH) {
            throw ApiException.invalidExternalUrl(field, NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", CourseExternalGroup.URL_LENGTH), "External URL is longer than 1024 characters.");
        }
    }

    private static ApiException notAllowed(final String field, final String detail) {
        return ApiException.invalidExternalUrl(field, NotificationsErrorCode.VALIDATION_INVALID_VALUE, Map.of(),
                detail);
    }

    private static boolean hasCode(final String path) {
        return path != null && path.length() > 1 && !path.contains("//");
    }

    private static URI https(final String raw) {
        if (raw == null || raw.isBlank() || raw.indexOf('@') >= 0 || raw.indexOf('\\') >= 0) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > CourseExternalGroup.URL_LENGTH) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (!REQUIRED_SCHEME.equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) {
            return null;
        }
        if (uri.getQuery() != null || uri.getFragment() != null || uri.getHost() == null) {
            return null;
        }
        return uri;
    }

    private static String host(final URI uri) {
        return uri.getHost().toLowerCase(Locale.ROOT);
    }
}
