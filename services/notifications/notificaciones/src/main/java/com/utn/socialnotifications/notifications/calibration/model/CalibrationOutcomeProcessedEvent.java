package com.utn.socialnotifications.notifications.calibration.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Evento de calibración ya procesado por el listener de avisos al docente.
 *
 * <p>Vive en su propia tabla, separada de {@code processed_events}: esa tabla se indexa solo por
 * {@code event_id}, y marcar allí un evento impediría que otro consumidor lo procese.</p>
 */
@Entity
@Table(name = "calibration_outcome_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class CalibrationOutcomeProcessedEvent {

    /** Identificador del evento. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Momento en que se procesó. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /** Requerido por JPA. */
    protected CalibrationOutcomeProcessedEvent() {
        // Requerido por JPA.
    }

    /**
     * Crea la fila de idempotencia.
     *
     * @param processedEventId identificador del evento.
     * @param processedTimestamp momento del procesamiento.
     */
    public CalibrationOutcomeProcessedEvent(final UUID processedEventId, final Instant processedTimestamp) {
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
