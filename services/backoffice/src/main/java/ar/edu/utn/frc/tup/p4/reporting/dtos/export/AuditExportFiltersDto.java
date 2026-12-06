package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Filters of a PARAMETERS_AUDIT export: the same ones GET /audit takes, so the
 * file holds the rows the audit screen shows. Every field is optional.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Filtros de la exportación de auditoría; los mismos que GET /audit")
public class AuditExportFiltersDto {

    /** Parameter key to match, e.g. PAR-13. */
    @Schema(description = "Clave del parámetro", example = "PAR-13")
    private String resource;

    /** Author of the change, as GET /audit reads it. */
    @JsonProperty("actor_id")
    @JsonAlias("actorId")
    @Schema(description = "Autor del cambio", example = "5b1f0a52-7c1e-4d0a-9a55-0d6f6c2b7a10")
    private String actorId;

    /** Event types accepted by the audit endpoint. */
    @JsonProperty("event_type")
    @JsonAlias("eventType")
    @Schema(description = "Audit event types", example = "[\"PARAMETER_CHANGED\"]")
    private List<String> eventType;

    /** Entity types; absent in older jobs means all types. */
    @JsonProperty("entity_type")
    @JsonAlias("entityType")
    private List<String> entityType;

    /** Course associated with the audited action. */
    @JsonProperty("course_id")
    @JsonAlias("courseId")
    private UUID courseId;

    /** Literal search across historical audit fields. */
    private String q;

    /** Public sort expression; absent in older jobs means newest first. */
    private String sort;

    /** First instant, inclusive. */
    @Schema(description = "Desde (ISO-8601, inclusive)", example = "2026-10-15T03:00:00Z")
    private Instant from;

    /** Last instant, inclusive. */
    @Schema(description = "Hasta (ISO-8601, inclusive)", example = "2026-10-23T02:59:00Z")
    private Instant to;
}
