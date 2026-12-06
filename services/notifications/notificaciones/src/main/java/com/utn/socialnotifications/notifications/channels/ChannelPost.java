package com.utn.socialnotifications.notifications.channels;

/**
 * Outcome of one post to Telegram or Discord.
 *
 * @param kind what the call did.
 * @param waitMillis pause requested by a 429 response, otherwise zero.
 */
public record ChannelPost(Kind kind, long waitMillis) {

    /**
     * The channel accepted the message.
     *
     * @return a delivered post.
     */
    public static ChannelPost delivered() {
        return new ChannelPost(Kind.DELIVERED, 0L);
    }

    /**
     * The call was not made.
     *
     * @return a skipped post.
     */
    public static ChannelPost skipped() {
        return new ChannelPost(Kind.SKIPPED, 0L);
    }

    /**
     * The bot can no longer post in that chat.
     *
     * @return a blocked post.
     */
    public static ChannelPost blocked() {
        return new ChannelPost(Kind.BLOCKED, 0L);
    }

    /**
     * The post failed and should be tried again later.
     *
     * @return a failed post.
     */
    public static ChannelPost failed() {
        return new ChannelPost(Kind.FAILED, 0L);
    }

    /**
     * The channel asked the caller to wait.
     *
     * @param millis pause from Retry-After or retry_after.
     * @return a post that must be retried after the pause.
     */
    public static ChannelPost retryAfter(final long millis) {
        return new ChannelPost(Kind.RETRY, millis);
    }

    /**
     * How one external post ended.
     */
    public enum Kind {

        /** HTTP 200 or 204. */
        DELIVERED,

        /** Missing token, body or destination. */
        SKIPPED,

        /** HTTP 429. */
        RETRY,

        /** HTTP 403 from Telegram. */
        BLOCKED,

        /** Any other failure. */
        FAILED
    }
}
