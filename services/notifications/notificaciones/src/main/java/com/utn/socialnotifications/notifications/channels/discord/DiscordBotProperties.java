package com.utn.socialnotifications.notifications.channels.discord;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Discord application values used to invite the faculty bot and bind personal accounts.
 */
@Component
public class DiscordBotProperties {

    /** Discord application client id. */
    private final String applicationId;

    /** Discord OAuth redirect URI registered for the faculty bot. */
    private final String callbackUri;

    /** Discord OAuth redirect URI registered for personal identify. */
    private final String userCallbackUri;

    /**
     * Reads the values from the environment.
     *
     * @param configuredClientId Discord application client id.
     * @param configuredRedirectUri Discord OAuth redirect URI for the faculty bot.
     * @param configuredUserRedirectUri Discord OAuth redirect URI for personal identify.
     */
    @Autowired
    public DiscordBotProperties(
            @Value("${app.channels.discord.client-id:}") final String configuredClientId,
            @Value("${app.channels.discord.redirect-uri:}") final String configuredRedirectUri,
            @Value("${app.channels.discord.user-redirect-uri:}") final String configuredUserRedirectUri) {
        this.applicationId = configuredClientId == null ? "" : configuredClientId.trim();
        this.callbackUri = configuredRedirectUri == null ? "" : configuredRedirectUri.trim();
        this.userCallbackUri = configuredUserRedirectUri == null ? "" : configuredUserRedirectUri.trim();
    }

    /**
     * Reads bot values only. Used by group tests that do not exercise personal OAuth.
     *
     * @param configuredClientId Discord application client id.
     * @param configuredRedirectUri Discord OAuth redirect URI for the faculty bot.
     */
    public DiscordBotProperties(final String configuredClientId, final String configuredRedirectUri) {
        this(configuredClientId, configuredRedirectUri, "");
    }

    /**
     * Gets the Discord application client id.
     *
     * @return client id, or blank when the bot is not configured.
     */
    public String clientId() {
        return applicationId;
    }

    /**
     * Gets the redirect URI Discord calls after the professor invites the bot.
     *
     * @return redirect URI, or blank when the bot is not configured.
     */
    public String redirectUri() {
        return callbackUri;
    }

    /**
     * Gets the redirect URI Discord calls after a user authorizes identify.
     *
     * @return user redirect URI, or blank when personal OAuth is not configured.
     */
    public String userRedirectUri() {
        return userCallbackUri;
    }
}
