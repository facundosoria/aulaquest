package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Un evento de dominio pendiente de publicar, escrito en la misma transaccion que
 * el cambio que lo origina (patron outbox, HU32-CA7).
 *
 * <p>El envio a Kafka ({@code OutboxEventPublisher}) lee las filas {@code PENDING} y no tiene que
 * recalcular nada: el {@code payload} es el sobre completo, ya serializado.</p>
 *
 * <p>CI-76 - las marcas de tiempo son {@link Instant} y persisten como timestamptz.</p>
 */
@Entity
@Table(name = "outbox_event", schema = "teoricos")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OutboxEventEntity extends SoftDeletable {

    /** Estado inicial de toda fila: todavia no se envio. */
    public static final String STATUS_PENDING = "PENDING";

    /** El broker acuso la fila. */
    public static final String STATUS_PUBLISHED = "PUBLISHED";

    /** Contrato G04-Motor v0.5, §5: primera espera tras un fallo, en segundos. */
    private static final long INITIAL_RETRY_SECONDS = 5;

    /** Espera maxima entre reintentos, en segundos. */
    private static final long MAX_RETRY_SECONDS = 300;

    /** Desde el septimo fallo la espera alcanza el tope; limita el desplazamiento. */
    private static final int MAX_RETRY_EXPONENT = 6;

    /** Longitud de los identificadores cortos (tipo de evento, agregado, estado). */
    private static final int SHORT_LENGTH = 64;

    /** Longitud del topico y de la clave. */
    private static final int LONG_LENGTH = 255;

    /** Longitud del estado. */
    private static final int STATUS_LENGTH = 16;

    /** Identificador de la fila. */
    @Id
    @Column(name = "outbox_id", nullable = false, updatable = false)
    private UUID outboxId;

    /** Identificador del evento, el que viaja en el envelope y deduplica del lado del consumidor. */
    @Column(name = "event_id", nullable = false, unique = true, updatable = false)
    private UUID eventId;

    /**
     * HU112 - The organization of the aggregate the event talks about, taken from its persisted row when
     * the event is enqueued (also from schedulers), never from the request.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El tipo de evento, por ejemplo {@code CHALLENGE_CORRECTED}. */
    @Column(name = "event_type", nullable = false, length = SHORT_LENGTH)
    private String eventType;

    /** El tipo del agregado que cambio, por ejemplo {@code EVALUATION}. */
    @Column(name = "aggregate_type", nullable = false, length = SHORT_LENGTH)
    private String aggregateType;

    /** El id del agregado que cambio. */
    @Column(name = "aggregate_id", nullable = false, length = SHORT_LENGTH)
    private String aggregateId;

    /** El topico al que va el evento cuando se publique a Kafka. */
    @Column(name = "destination_topic", nullable = false, length = LONG_LENGTH)
    private String destinationTopic;

    /** La clave de particion: define el orden de los eventos del mismo agregado. */
    @Column(name = "kafka_key", nullable = false, length = LONG_LENGTH)
    private String kafkaKey;

    /** El sobre completo del evento, como texto JSON ya serializado. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private String payload;

    /** {@code PENDING} o {@code PUBLISHED}; ningun fallo abandona la entrega (contrato v0.5, §5.1). */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Cuantas veces se intento publicar. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Proximo envio permitido; las filas nuevas quedan disponibles de inmediato. */
    @Builder.Default
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt = Instant.EPOCH;

    /** Cuando se escribio la fila, en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Cuando se publico, o {@code null} si todavia no. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /**
     * Marca la fila como publicada.
     *
     * @param when cuando acuso el broker, en UTC
     */
    public void markPublished(final Instant when) {
        if (this.attempts < Integer.MAX_VALUE) {
            this.attempts++;
        }
        this.status = STATUS_PUBLISHED;
        this.publishedAt = when;
    }

    /**
     * Contrato G04-Motor v0.5, §5.1: conserva el evento pendiente y programa su backoff sin limite de intentos.
     *
     * @param when cuando fallo el envio, en UTC
     */
    public void registerFailedAttempt(final Instant when) {
        if (STATUS_PUBLISHED.equals(this.status)) {
            return;
        }
        if (this.attempts < Integer.MAX_VALUE) {
            this.attempts++;
        }
        this.status = STATUS_PENDING;
        final long delay = Math.min(MAX_RETRY_SECONDS,
                INITIAL_RETRY_SECONDS << Math.min(this.attempts - 1, MAX_RETRY_EXPONENT));
        this.nextAttemptAt = when.plusSeconds(delay);
    }
}
