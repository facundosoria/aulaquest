package com.utn.socialnotifications.notifications.externalgroup;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Remembers which channel already accepted one broadcast.
 * The row commits on its own, so a later retry does not post it twice.
 */
@Service
public class ExternalBroadcastLedger {

    /** Idempotency rows of this consumer. */
    private final CourseExternalBroadcastRepository sent;

    /** Clock for the row timestamp. */
    private final Clock clock;

    /**
     * Creates the ledger.
     *
     * @param broadcasts idempotency rows.
     * @param timeClock clock.
     */
    public ExternalBroadcastLedger(final CourseExternalBroadcastRepository broadcasts, final Clock timeClock) {
        this.sent = broadcasts;
        this.clock = timeClock;
    }

    /**
     * Reports whether this channel already accepted the event.
     *
     * @param eventId bus event identifier.
     * @param consumer channel mark.
     * @return true when a row exists.
     */
    public boolean marked(final UUID eventId, final String consumer) {
        return eventId != null && sent.existsById(new CourseExternalBroadcastId(eventId, consumer));
    }

    /**
     * Stores one accepted channel. A null event has nothing to store.
     *
     * @param eventId bus event identifier.
     * @param consumer channel mark.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void mark(final UUID eventId, final String consumer) {
        if (eventId == null || marked(eventId, consumer)) {
            return;
        }
        sent.save(new CourseExternalBroadcast(eventId, consumer, clock.instant()));
    }
}
