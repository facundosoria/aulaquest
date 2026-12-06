package com.utn.socialnotifications.notifications.channels.mail.transport;

import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;

public class MailTransportException extends RuntimeException {

    private final FailureReason reason;

    public MailTransportException(final FailureReason failureReason, final String message, final Throwable cause) {
        super(message, cause);
        this.reason = failureReason;
    }

    public FailureReason getReason() {
        return reason;
    }
}
