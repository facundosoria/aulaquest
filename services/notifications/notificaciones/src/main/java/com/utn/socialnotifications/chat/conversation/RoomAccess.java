package com.utn.socialnotifications.chat.conversation;

/**
 * How a room shows up in the conversation list.
 */
public enum RoomAccess {

    /** Listed and writable. */
    OPEN,

    /** Listed because it existed. Writing is closed. */
    CLOSED,

    /** Removed from the list. Fran reads the archive effect to purge or keep it. */
    HIDDEN
}
