package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One event accepted from another team, as listed by the ingestion monitor
 * (S7, HU08). The raw payload is not exposed.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Evento aceptado de otro tema. No expone el payload.")
public class IngestedEventDto {

    /** Row of the event in ingested_event: what the event detail is asked by. */
    @Schema(description = "Identificador de la fila en ingested_event (detalle del evento)")
    private UUID id;

    /** eventId carried by the envelope. */
    @Schema(description = "eventId del envelope", example = "18c9d0e1-f2a3-4456-78bc-901234567890")
    @JsonProperty("event_id")
    private String eventId;

    /** Team that published the event. */
    @Schema(description = "Tema que publico el evento", example = "T03")
    @JsonProperty("source_team")
    private String sourceTeam;

    /** Topic the event was read from. */
    @Schema(description = "Topic del que se leyo", example = "challenges.events")
    private String topic;

    /** eventType carried by the envelope. */
    @Schema(description = "eventType del envelope", example = "CHALLENGE_COMPLETED")
    @JsonProperty("event_type")
    private String eventType;

    /** producer carried by the envelope. */
    @Schema(description = "producer del envelope", example = "tema-03-challenges-service")
    private String producer;

    /** Envelope timestamp, set by the producer. */
    @Schema(description = "Instante en que el productor genero el evento", example = "2026-09-19T15:20:00Z")
    @JsonProperty("occurred_at")
    private OffsetDateTime occurredAt;

    /** Instant the Backoffice accepted the event. */
    @Schema(description = "Instante en que el Backoffice acepto el evento", example = "2026-09-19T15:20:01Z")
    @JsonProperty("received_at")
    private OffsetDateTime receivedAt;

    /** Course (cohort) of the event, from its payload; null for the platform. */
    @Schema(description = "Course (cohort) of the event; null when it belongs to the platform",
            example = "6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")
    @JsonProperty("course_id")
    private String courseId;

    /** COURSE with a course; PLATFORM ("Plataforma / Global") without one. */
    @Schema(description = "COURSE when the event carries a course; PLATFORM when it belongs to the platform",
            example = "PLATFORM")
    private IngestionScope scope;

    /** Challenge the event refers to, from its payload; null when it names none (#223). */
    @Schema(description = "Challenge the event refers to; null when the event names no challenge",
            example = "3b2a1c0d-9e8f-4a7b-8c6d-5e4f3a2b1c0d", nullable = true)
    @JsonProperty("challenge_id")
    private String challengeId;
}
