package com.utn.socialnotifications.chat.live;

/**
 * How many people of a course are online, for a group chat's title.
 *
 * @param available whether a number was read at all; false shows no indicator.
 * @param online how many are online, zero when not available.
 */
public record ChannelOnlineCount(boolean available, int online) {

    /**
     * The answer when nothing can be said, which is not a zero.
     *
     * @return a not-available count.
     */
    public static ChannelOnlineCount noData() {
        return new ChannelOnlineCount(false, 0);
    }
}
