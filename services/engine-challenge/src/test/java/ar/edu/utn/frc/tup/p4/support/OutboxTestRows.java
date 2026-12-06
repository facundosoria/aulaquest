package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import java.util.List;

/**
 * Splits the outbox rows of an attempt into business events and status signals, so a test about
 * one kind is not affected by the other.
 */
public final class OutboxTestRows {

    private OutboxTestRows() {
    }

    /**
     * Returns the rows that are not attempt status signals (closure, abort, expiry and other business events).
     *
     * @param rows outbox rows read for an aggregate
     * @return the rows whose aggregate type is not {@code AttemptStatus}
     */
    public static List<OutboxEventEntity> businessEvents(List<OutboxEventEntity> rows) {
        return rows.stream()
                .filter(row -> !AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_STATUS.equals(row.getAggregateType()))
                .toList();
    }

    /**
     * Returns only the attempt status signal rows ({@code ATTEMPT_STATUS_CHANGED}).
     *
     * @param rows outbox rows read for an aggregate
     * @return the rows whose aggregate type is {@code AttemptStatus}
     */
    public static List<OutboxEventEntity> statusSignals(List<OutboxEventEntity> rows) {
        return rows.stream()
                .filter(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_STATUS.equals(row.getAggregateType()))
                .toList();
    }
}
