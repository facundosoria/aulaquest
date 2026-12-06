package com.utn.socialnotifications.chat.request;

/**
 * Where a pending request shows up for its recipient.
 */
public enum MessageRequestFolder {

    /** The pair shared an active course when the request was sent. */
    INBOX,

    /** The pair shared no active course. */
    SPAM
}
