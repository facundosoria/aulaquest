package com.utn.socialnotifications.notifications.channels.mail.entities;

public enum FailureReason {
    UNKNOWN_TEMPLATE,
    INVALID_REQUEST,
    PRODUCER_QUOTA,
    RECIPIENT_QUOTA,
    TRANSPORT_TRANSIENT,
    TRANSPORT_PERMANENT,
    RENDER_ERROR
}
