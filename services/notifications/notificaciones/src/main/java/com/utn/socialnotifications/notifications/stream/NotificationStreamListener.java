package com.utn.socialnotifications.notifications.stream;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Forwards a committed bell change to the user's open streams.
 */
@Component
public class NotificationStreamListener {

    /** Shared stream dispatcher. */
    private final NotificationStreamDispatcher dispatcher;

    /**
     * Creates the listener.
     *
     * @param streamDispatcher shared stream dispatcher.
     */
    public NotificationStreamListener(final NotificationStreamDispatcher streamDispatcher) {
        this.dispatcher = streamDispatcher;
    }

    /**
     * Sends the event after the surrounding transaction commits.
     * When the publisher has no transaction, the event is sent immediately.
     * A chat message or mention is not sent: the bell does not show it.
     *
     * @param signal user and payload to forward.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCommitted(final UserNotificationStreamSignal signal) {
        if (!signal.shownInBell()) {
            return;
        }
        dispatcher.dispatch(signal.organizationId(), signal.userId(), signal.event());
    }
}
