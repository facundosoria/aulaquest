package com.utn.socialnotifications.chat.request;

/**
 * Where a message request stands.
 */
@SuppressWarnings("PMD.CommentSize")
public enum MessageRequestStatus {

    /** Waiting for the recipient. Only the requester's first message is in the room. */
    PENDING,

    /** The recipient accepted it, or wrote back: both may write. */
    ACCEPTED,

    /** The recipient declined it. The requester is told once, through the bell. */
    DECLINED
}
