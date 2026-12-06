package com.utn.socialnotifications.notifications.channels.mail.core;

import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;

public record DispatchOutcome(Type type, FailureReason reason, RetryPolicyClass retryPolicy, String error) {

    public enum Type {
        SENT,
        DUPLICATE,
        RETRY_ORPHANED,
        RETRYABLE,
        TERMINAL
    }

    public static DispatchOutcome sent() {
        return new DispatchOutcome(Type.SENT, null, null, null);
    }

    public static DispatchOutcome duplicate() {
        return new DispatchOutcome(Type.DUPLICATE, null, null, null);
    }

    public static DispatchOutcome retryOrphaned() {
        return new DispatchOutcome(Type.RETRY_ORPHANED, null, null, null);
    }

    public static DispatchOutcome retryable(final FailureReason reason, final RetryPolicyClass retryPolicy,
                                            final String error) {
        return new DispatchOutcome(Type.RETRYABLE, reason, retryPolicy, error);
    }

    public static DispatchOutcome terminal(final FailureReason reason, final String error) {
        return new DispatchOutcome(Type.TERMINAL, reason, null, error);
    }
}
