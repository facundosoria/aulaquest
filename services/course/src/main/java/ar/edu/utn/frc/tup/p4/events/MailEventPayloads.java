package ar.edu.utn.frc.tup.p4.events;

import java.time.Instant;
import java.util.UUID;

/** Payload contracts for events consumed from notifications.events. */
public interface MailEventPayloads {

    // E5: what became of a mail; correlationId is the roster entry it belongs to.
    record MailDeliveryResult(
            UUID mailEventId,
            String correlationId,
            String recipient,
            String status,
            String reason,
            Instant occurredAt) {
    }
}
