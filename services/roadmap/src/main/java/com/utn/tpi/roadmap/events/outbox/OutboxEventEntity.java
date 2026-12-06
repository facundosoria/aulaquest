package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.entities.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Entidad de persistencia para eventos encolados en el Transactional Outbox (T-01.12.5).
 * Hereda id, created_at, deleted_at y softDelete de {@link BaseEntity}.
 */
@Entity
@Table(name = "outbox_event")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@SuppressWarnings("PMD.CommentSize")
public class OutboxEventEntity extends BaseEntity {

    /** Longitud máxima para tipo de evento. */
    private static final int EVENT_TYPE_MAX_LENGTH = 64;

    /** Longitud máxima para tipo de agregado. */
    private static final int AGGREGATE_TYPE_MAX_LENGTH = 64;

    /** Longitud máxima para clave de particionamiento. */
    private static final int MESSAGE_KEY_MAX_LENGTH = 64;

    /** Longitud máxima para estado del outbox. */
    private static final int STATUS_MAX_LENGTH = 16;

    /** Longitud máxima para nombre del topic destino. */
    private static final int TOPIC_MAX_LENGTH = 255;

    /** Longitud máxima para el identificador de la instancia que reclama el evento. */
    private static final int LOCKED_BY_MAX_LENGTH = 100;

    /** Tope de caracteres para almacenar el mensaje de error. */
    private static final int MAX_ERROR_LENGTH = 1000;

    /** Tope de desplazamiento exponencial para evitar desbordes del cálculo del backoff. */
    private static final int MAX_BACKOFF_SHIFT = 20;

    /** Fracción mínima del backoff usada como piso del jitter (equal jitter). */
    private static final double JITTER_FLOOR_RATIO = 0.5d;

    /** Maximum length for W3C trace and request correlation headers. */
    private static final int CORRELATION_HEADER_MAX_LENGTH = 128;

    /** Organization owning the aggregate that produced this event. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** W3C trace header from the originating request or event. */
    @Column(name = "traceparent", length = CORRELATION_HEADER_MAX_LENGTH)
    private String traceparent;

    /** Request correlation id from the originating request or event. */
    @Column(name = "request_id", length = CORRELATION_HEADER_MAX_LENGTH)
    private String requestId;

    /** Identificador único del evento para idempotencia del bus. */
    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    /** Tipo de evento del contrato (por ejemplo NODE_COMPLETED). */
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_MAX_LENGTH)
    private String eventType;

    /** Tipo de agregado de dominio (por ejemplo NODE). */
    @Column(name = "aggregate_type", nullable = false, length = AGGREGATE_TYPE_MAX_LENGTH)
    private String aggregateType;

    /** Identificador del agregado de dominio (por ejemplo nodeId). */
    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    /** Cohorte del curso (RF-NFR-01, DoD nivel 1). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Message key de Kafka (studentId). */
    @Column(name = "message_key", nullable = false, length = MESSAGE_KEY_MAX_LENGTH)
    private String messageKey;

    /** Envelope completo serializado en formato JSON. */
    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    /** Estado actual de la publicación en outbox. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_MAX_LENGTH)
    @Builder.Default
    private OutboxStatus status = OutboxStatus.PENDING;

    /** Cantidad de intentos de envío realizados. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Último error registrado durante el intento de publicación. */
    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    /** Topic de Kafka efectivo en el que se publicó el evento. */
    @Column(name = "destination_topic", length = TOPIC_MAX_LENGTH)
    private String destinationTopic;

    /** Momento en el que se confirmó la publicación en el broker. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /**
     * Próximo instante habilitado para reintentar la publicación.
     * {@code null} significa que el evento es elegible de inmediato.
     */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    /** Vencimiento del lock de reclamo; un PROCESSING vencido se puede recuperar. */
    @Column(name = "locked_until")
    private Instant lockedUntil;

    /** Identificador de la instancia que reclamó el evento para publicarlo. */
    @Column(name = "locked_by", length = LOCKED_BY_MAX_LENGTH)
    private String lockedBy;

    /**
     * Marca el evento como publicado exitosamente.
     *
     * @param topic topic en el que se confirmó la publicación
     * @param at momento de confirmación; si es null se toma now()
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void markPublished(String topic, Instant at) {
        this.destinationTopic = topic;
        this.publishedAt = at != null ? at : Instant.now();
        this.status = OutboxStatus.PUBLISHED;
        this.nextAttemptAt = null;
        clearLock();
    }

    /**
     * Registra un intento fallido de publicación, incrementando attempts
     * y pasando a {@link OutboxStatus#FAILED} si alcanza o supera maxAttempts.
     *
     * @param error mensaje descriptivo del error ocurrido
     * @param maxAttempts tope máximo de intentos antes de pasar a FAILED
     */
    public void markFailedAttempt(String error, int maxAttempts) {
        this.attempts++;
        this.lastError = truncate(error);
        this.status = this.attempts >= maxAttempts ? OutboxStatus.FAILED : OutboxStatus.PENDING;
        clearLock();
    }

    /**
     * Reserva el evento para una instancia durante la publicación en dos fases.
     *
     * @param expiresAt instante en el que vence el reclamo
     * @param owner identificador de la instancia que publica
     */
    public void markProcessing(Instant expiresAt, String owner) {
        this.status = OutboxStatus.PROCESSING;
        this.lockedUntil = expiresAt;
        this.lockedBy = owner;
    }

    /**
     * Libera el reclamo del evento.
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void clearLock() {
        this.lockedUntil = null;
        this.lockedBy = null;
    }

    /**
     * Indica si el evento quedó reclamado y su lock ya venció.
     * Un PROCESSING sin fecha de vencimiento se considera vencido para poder recuperarlo.
     *
     * @param now instante de referencia; si es null se toma now()
     * @return true si el evento está en PROCESSING y el lock venció
     */
    public boolean isLockExpired(Instant now) {
        if (this.status != OutboxStatus.PROCESSING) {
            return false;
        }
        if (this.lockedUntil == null) {
            return true;
        }
        Instant reference = now != null ? now : Instant.now();
        return !this.lockedUntil.isAfter(reference);
    }

    /**
     * Programa el próximo intento con backoff exponencial y jitter.
     * El primer reintento espera como máximo {@code baseDelay}; cada intento
     * duplica el tope hasta {@code maxDelay}. El jitter evita que varias
     * instancias reintenten al mismo tiempo. Un evento {@link OutboxStatus#FAILED}
     * queda sin próximo intento (terminal).
     *
     * @param now instante de referencia; si es null se toma now()
     * @param baseDelay demora base del primer reintento
     * @param maxDelay tope máximo de la demora
     */
    public void scheduleNextAttempt(Instant now, Duration baseDelay, Duration maxDelay) {
        scheduleNextAttempt(now, baseDelay, maxDelay, ThreadLocalRandom.current().nextDouble());
    }

    /**
     * Variante determinista para pruebas: recibe la fracción de jitter a aplicar.
     *
     * @param now instante de referencia; si es null se toma now()
     * @param baseDelay demora base del primer reintento
     * @param maxDelay tope máximo de la demora
     * @param jitterRatio fracción entre 0 y 1 dentro del rango de jitter
     */
    @SuppressWarnings("PMD.NullAssignment")
    void scheduleNextAttempt(Instant now, Duration baseDelay, Duration maxDelay, double jitterRatio) {
        if (this.status == OutboxStatus.FAILED) {
            this.nextAttemptAt = null;
            return;
        }
        long baseMillis = Math.max(1L, baseDelay == null ? 1L : baseDelay.toMillis());
        long maxMillis = Math.max(baseMillis, maxDelay == null ? baseMillis : maxDelay.toMillis());
        long exponential = calculateExponentialDelay(baseMillis, maxMillis);
        double jitter = Math.min(1.0d, Math.max(0.0d, jitterRatio));
        long floor = (long) (exponential * JITTER_FLOOR_RATIO);
        long delay = floor + (long) ((exponential - floor) * jitter);
        Instant reference = now != null ? now : Instant.now();
        this.nextAttemptAt = reference.plusMillis(delay);
    }

    private long calculateExponentialDelay(long baseMillis, long maxMillis) {
        int shift = Math.min(Math.max(this.attempts - 1, 0), MAX_BACKOFF_SHIFT);
        long exponential = baseMillis;
        for (int i = 0; i < shift && exponential < maxMillis; i++) {
            exponential = exponential > maxMillis / 2 ? maxMillis : exponential * 2;
        }
        return Math.min(exponential, maxMillis);
    }

    private String truncate(String text) {
        if (text != null && text.length() > MAX_ERROR_LENGTH) {
            return text.substring(0, MAX_ERROR_LENGTH);
        }
        return text;
    }
}
