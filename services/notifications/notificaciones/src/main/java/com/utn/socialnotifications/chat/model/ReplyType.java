package com.utn.socialnotifications.chat.model;

/**
 * How a message relates to the one it answers. A thread reply or a quote without a parent is not
 * representable: the schema rejects it.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ReplyType {

    /** Sent into the channel, answering nothing. */
    DIRECT,

    /** Reply shown inside a thread, apart from the main flow. */
    THREAD_REPLY,

    /** Reply quoting the parent's text in the main flow. */
    QUOTE
}
