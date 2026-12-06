package ar.edu.utn.frc.tup.p4.services;

/**
 * Delivers pending transactional-outbox rows to Kafka (US-138 T07, design
 * KD6; transactional-outbox spec: "Relay delivery"). Kafka-only: the
 * {@code mock} transport delivers through {@code LoopbackDispatcher}
 * instead.
 */
public interface OutboxRelayService {

    /**
     * Reads one bounded batch of deliverable outbox rows (not processed, not
     * failed), oldest first, and sends each sequentially keyed by its message
     * key (KD5). Marks a row {@code processed = true} only after a successful
     * send acknowledgment. A failed send does not end the tick: the row is
     * retried on a later tick after a growing wait and, after the maximum of
     * attempts, left in the failure state (US-5219 T06). The rows behind a
     * failed or waiting row with the same key are skipped for the tick, so the
     * order per key is kept; the rows of other keys are still sent.
     */
    void relayPendingEvents();
}
