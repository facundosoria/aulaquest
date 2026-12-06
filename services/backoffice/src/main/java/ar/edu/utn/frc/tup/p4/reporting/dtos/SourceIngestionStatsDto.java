package ar.edu.utn.frc.tup.p4.reporting.dtos;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHealthStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Ingestion statistics and data freshness of one source theme (HU08, HU10). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SourceIngestionStatsDto {

    /** Source theme, e.g. "T03". */
    @JsonProperty("source_team")
    private String sourceTeam;

    /** Instant of the last event received, or null when none arrived yet. */
    @JsonProperty("last_event_at")
    private OffsetDateTime lastEventAt;

    /** Events processed for the first time. */
    @JsonProperty("events_processed")
    private long eventsProcessed;

    /** Duplicated events discarded by eventId. */
    @JsonProperty("duplicates_discarded")
    private long duplicatesDiscarded;

    /** Malformed events forwarded to the Dead Letter Topic. */
    @JsonProperty("dead_lettered")
    private long deadLettered;

    /**
     * True when the last event is older than the freshness threshold (PAR-23).
     */
    private boolean stale;

    /** Minutes elapsed since the last event, or null when none arrived yet. */
    @JsonProperty("minutes_since_last_event")
    private Long minutesSinceLastEvent;

    /** Freshness threshold in minutes (PAR-23, 15 by default). */
    @JsonProperty("threshold_minutes")
    private Integer thresholdMinutes;

    /** Events accepted in the last hour (received_at), duplicates and DLT excluded. */
    @Schema(description = "Eventos aceptados en la ultima hora", example = "42")
    @JsonProperty("events_last_hour")
    private long eventsLastHour;

    /**
     * Share of events sent to the DLT since the counters started, between 0
     * and 1 with 4 decimals: dead_lettered / (events_processed + dead_lettered).
     */
    @Schema(description = "Proporcion de eventos a la DLT sobre procesados + DLT (0 a 1, 4 decimales); "
            + "los duplicados no cuentan. 0 sin eventos", example = "0.2000")
    @JsonProperty("error_ratio")
    private BigDecimal errorRatio;

    /** Health light: STALE first, then DEGRADED above 5% of errors, otherwise HEALTHY. */
    @Schema(description = "STALE si esta desactualizado; si no, DEGRADED con error_ratio mayor a 0.05; "
            + "si no, HEALTHY", example = "DEGRADED")
    @JsonProperty("health_status")
    private IngestionHealthStatus healthStatus;
}
