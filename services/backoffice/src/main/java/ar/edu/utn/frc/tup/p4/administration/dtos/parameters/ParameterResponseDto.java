package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Current state of a global parameter.
 * It never exposes who modified the parameter nor its history (RF-CFG-05).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Current state of a global parameter. Never exposes change author nor history.")
public class ParameterResponseDto {

    /**
     * Parameter identifier in the registry, e.g. "PAR-01".
     */
    @Schema(description = "Parameter identifier in registry (PAR-XX)", example = "PAR-13")
    private String key;

    /**
     * Human-readable name of the parameter.
     */
    @Schema(description = "Human-readable name of the parameter", example = "Max retries")
    private String name;

    /**
     * Technical description of what the parameter controls.
     */
    @Schema(description = "Technical description of what the parameter controls")
    private String description;

    /**
     * Current value. Free JSON (number, text, array or object) whose shape
     * depends on each parameter.
     */
    @Schema(description = "Current value. Free JSON shape depending on parameter definition", example = "3")
    private Object value;

    /**
     * Current version number, incremented on every change.
     */
    @Schema(description = "Current version number, incremented on every change", example = "2")
    private Integer version;

    /**
     * Status of the parameter (CONFIRMED or CANDIDATE).
     */
    @Schema(description = "Status of the parameter: CONFIRMED or CANDIDATE", example = "CONFIRMED")
    private String status;

    // Idempotency-Key replays read responses cached before the snake_case
    // wire (24 h TTL): the aliases keep their value_type and updated_at.
    /**
     * Data type of the value (INTEGER, STRING, OBJECT, etc.).
     */
    @Schema(description = "Value data type: INTEGER, STRING, OBJECT, etc.", example = "INTEGER")
    @JsonProperty("value_type")
    @JsonAlias("valueType")
    private String valueType;

    /**
     * Consumer microservices of this parameter.
     */
    @Schema(description = "Consumer microservices of this parameter")
    private List<String> consumers;

    /**
     * Classification: COURSE or SYSTEM.
     */
    @Schema(description = "Parameter classification: COURSE or SYSTEM", example = "COURSE")
    @JsonProperty("parameter_type")
    @JsonAlias("parameterType")
    private String parameterType;

    /**
     * Timestamp of the last update.
     */
    @Schema(description = "Timestamp of the last update")
    @JsonProperty("updated_at")
    @JsonAlias("updatedAt")
    private LocalDateTime updatedAt;

    /** Stores or describes @JsonProperty("owner_microservice"). */
    @JsonProperty("owner_microservice")
    private String ownerMicroservice;

    /** Organization whose effective value was resolved; null for platform reads. */
    @Schema(description = "Organization whose value was resolved", example = "10000000-0000-4000-8000-000000000001")
    @JsonProperty("organization_id")
    private UUID organizationId;

    /** Ownership scope of the resolved definition. */
    @Schema(description = "Definition ownership scope", example = "PLATFORM")
    private String scope;

    /** Stores or describes origin. */
    private String origin;

    /** Stores or describes readiness. */
    private String readiness;

    /** Stores or describes dynamic. */
    private Boolean dynamic;

    /** Stores or describes drift. */
    private Boolean drift;
}
