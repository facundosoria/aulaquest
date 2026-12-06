package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Escribe un evento del bus en la tabla outbox, ya envuelto en su {@link EventEnvelope}.
 *
 * <p>Solo escribe: tiene que correr dentro de la transaccion del cambio que origina
 * el evento, para que si esa falla no quede ni el cambio ni el evento. La fila guarda
 * el sobre completo ya serializado, asi {@link OutboxEventPublisher} lo manda tal cual
 * sin recalcular nada, y el {@code eventId} del sobre es el mismo que el de la fila.</p>
 */
@Component
@RequiredArgsConstructor
public class OutboxEventWriter {

    /** La version de todos los payloads que publicamos hoy. */
    static final int EVENT_VERSION = 1;

    /** Donde se guarda la fila. */
    private final OutboxEventRepository outbox;

    /** Para serializar el sobre. */
    private final JsonMapper mapper;

    /** Topico y producer. */
    private final PlatformEventProperties properties;

    /**
     * Escribe un evento pendiente de publicar.
     *
     * @param event el evento a escribir
     * @return la fila escrita
     */
    public OutboxEventEntity write(final PendingEvent event) {
        return write(event, properties.getTopic());
    }

    /**
     * HU96 - Escribe un evento pendiente de publicar en otro topico del bus, por ejemplo
     * {@code notifications.events}. El publicador ya manda cada fila a su {@code destinationTopic}.
     *
     * @param event el evento a escribir
     * @param topic el topico de destino
     * @return la fila escrita
     */
    public OutboxEventEntity write(final PendingEvent event, final String topic) {
        final UUID eventId = UUID.randomUUID();
        final EventEnvelope<Object> envelope = new EventEnvelope<>(eventId, event.eventType(), EVENT_VERSION,
                event.occurredAt(), properties.getProducer(), event.organizationId(), event.payload());
        return outbox.save(OutboxEventEntity.builder()
                .outboxId(UUID.randomUUID())
                .eventId(eventId)
                .eventType(event.eventType())
                .organizationId(Objects.requireNonNull(event.organizationId(), "organizationId"))
                .aggregateType(event.aggregateType())
                .aggregateId(event.aggregateId())
                .destinationTopic(topic)
                .kafkaKey(event.key())
                .payload(mapper.writeValueAsString(envelope))
                .status(OutboxEventEntity.STATUS_PENDING)
                .attempts(0)
                .nextAttemptAt(event.occurredAt())
                .createdAt(event.occurredAt())
                .build());
    }

    /**
     * Un evento todavia sin escribir.
     *
     * @param organizationId HU112: the organization of the aggregate, read from its persisted row (never
     *                       from the request or a scheduler's context)
     * @param eventType     el tipo, por ejemplo {@code CHALLENGE_CORRECTED}
     * @param aggregateType el tipo del agregado que cambio, para encontrar sus eventos
     * @param aggregateId   el id de ese agregado
     * @param key           la clave de particion en Kafka: {@code attemptId} o {@code challengeId}, como el G05
     * @param payload       el cuerpo propio del tipo; nunca claves ni respuestas
     * @param occurredAt    cuando ocurrio el hecho, en UTC
     */
    public record PendingEvent(UUID organizationId, String eventType, String aggregateType, String aggregateId,
                               String key, Object payload, Instant occurredAt) {
    }
}
