package com.utn.socialnotifications.chat.broadcast;

/**
 * Delivery result of one broadcast recipient.
 */
public enum BroadcastRecipientStatus {

    /** The private message was stored. */
    SENT,

    /** The private message could not be stored. */
    FAILED
}
