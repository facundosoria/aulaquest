package com.utn.socialnotifications.chat.live;

/**
 * What can be said about one person's presence.
 *
 * <p>{@code UNKNOWN} is not a softer {@code OFFLINE}: see
 * {@link ChatUserPresenceService} for why they stay apart.</p>
 */
public enum UserPresenceStatus {

    /** The person has the application open. */
    ONLINE,

    /** Visible to the caller, and not connected. */
    OFFLINE,

    /** Nothing can be said: not visible, or presence unavailable. */
    UNKNOWN
}
