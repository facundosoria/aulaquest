package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import java.util.UUID;

/** Publication status of an attempt closure event.
 * @param aggregateId attempt identifier
 * @param eventType closure event type
 * @param status outbox publication status
 */
public record ClosureEventPublication(UUID aggregateId, String eventType, OutboxEventStatus status) {
}
