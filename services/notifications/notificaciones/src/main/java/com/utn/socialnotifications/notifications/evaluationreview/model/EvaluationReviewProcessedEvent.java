package com.utn.socialnotifications.notifications.evaluationreview.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Evento de revisión de notas ya procesado por el listener de avisos agrupados.
 *
 * <p>Tabla propia, separada de {@code processed_events}, por la misma razón que la de calibración: marcar
 * allí el evento impediría que otro consumidor lo procese.</p>
 */
@Entity
@Table(name = "evaluation_review_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class EvaluationReviewProcessedEvent {

    /** Identificador del evento. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Momento en que se procesó. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /** Requerido por JPA. */
    protected EvaluationReviewProcessedEvent() {
        // Requerido por JPA.
    }

    /**
     * Crea la fila de idempotencia.
     *
     * @param processedEventId identificador del evento.
     * @param processedTimestamp momento del procesamiento.
     */
    public EvaluationReviewProcessedEvent(final UUID processedEventId, final Instant processedTimestamp) {
        this.eventId = processedEventId;
        this.processedAt = processedTimestamp;
    }

    /**
     * Identificador del evento.
     *
     * @return el identificador.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Momento del procesamiento.
     *
     * @return el instante.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
