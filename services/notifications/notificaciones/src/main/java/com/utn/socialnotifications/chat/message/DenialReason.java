package com.utn.socialnotifications.chat.message;

/**
 * Why the send path refused a message before storing it.
 */
@SuppressWarnings("PMD.CommentSize")
public enum DenialReason {

    /** The sender is not a member of the room. */
    NOT_A_MEMBER,

    /** The room is listed but closed for writing. */
    ROOM_CLOSED,

    /** The room is archived and no longer listed. */
    ROOM_ARCHIVED,

    /** The room is not a conversation this sender may write in. */
    NOT_ALLOWED,

    /** The authorization chain has no rule, so nothing is allowed. */
    NO_RULES,

    /** The DIRECT room is still a pending message request, and its first message was written. */
    REQUEST_PENDING,

    /** The recipient declined the message request; the requester may not write until the cooldown ends. */
    REQUEST_DECLINED,

    /** The recipient has blocked the sender; the message is not delivered (HU-13 T03). */
    PEER_BLOCKED
}
