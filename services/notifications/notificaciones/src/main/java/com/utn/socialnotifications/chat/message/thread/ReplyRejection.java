package com.utn.socialnotifications.chat.message.thread;

/**
 * Why a reply is refused before anything is stored.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ReplyRejection {

    /** The parent and the reply type contradict each other, or the type does not exist. */
    INVALID_REPLY,

    /** The parent is not there for this sender: unknown, of another channel, blocked or pending. */
    PARENT_NOT_FOUND,

    /** A thread reply to a message that is already a reply: threads are one level deep. */
    NESTED_THREAD
}
