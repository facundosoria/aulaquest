package com.utn.socialnotifications.chat.teacher.broadcast;

/**
 * Delivery status for an individual recipient inside a broadcast batch (L5).
 */
public enum BroadcastDeliveryStatus {

    /** Message was successfully delivered to the recipient's direct channel. */
    SENT,

    /** Message delivery failed for this recipient. */
    FAILED
}
