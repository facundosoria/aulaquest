package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Response payload of a dynamic parameter definition in the catalog (SL-02).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Parameter definition metadata response")
public class ParameterDefinitionResponseDto {

    /**
     * Unique parameter key identifier.
     */
    @Schema(description = "Unique parameter key identifier", example = "t10.unit.characters_limit")
    @JsonProperty("param_key")
    private String paramKey;

    /**
     * Human-readable name.
     */
    @Schema(description = "Human-readable descriptive name", example = "Character limit per unit")
    private String name;

    /**
     * Functional description.
     */
    @Schema(description = "Functional description of what this parameter controls")
    private String description;

    /**
     * Owning or target microservice.
     */
    @Schema(description = "Owning microservice", example = "T10_ROADMAP")
    @JsonProperty("owner_microservice")
    private String ownerMicroservice;

    /** Ownership scope of the definition. */
    @Schema(description = "Definition ownership scope", example = "ORGANIZATION")
    private String scope;

    /**
     * Parameter classification: COURSE or SYSTEM.
     */
    @Schema(description = "Parameter classification: COURSE or SYSTEM", example = "COURSE")
    @JsonProperty("parameter_type")
    private String parameterType;

    /**
     * Value data type.
     */
    @Schema(description = "Value data type: INTEGER, DECIMAL, BOOLEAN, STRING, OBJECT", example = "INTEGER")
    @JsonProperty("value_type")
    private String valueType;

    /**
     * Validation rules metadata.
     */
    @Schema(description = "Validation rules declared for the parameter")
    @JsonProperty("validation_rules")
    private Object validationRules;

    /**
     * Factory default value.
     */
    @Schema(description = "Initial factory default value", example = "250")
    @JsonProperty("default_value")
    private Object defaultValue;

    /**
     * Status of the definition (ACTIVE or DEPRECATED).
     */
    @Schema(description = "Status of the definition", example = "ACTIVE")
    private String status;

    /** Stores or describes @JsonProperty("origin"). */
    @JsonProperty("origin")
    private String origin;

    /** Stores or describes readiness. */
    private String readiness;

    /** Stores or describes dynamic. */
    private Boolean dynamic;

    /** Stores or describes drift. */
    private Boolean drift;

    /**
     * Creation timestamp.
     */
    @Schema(description = "Creation timestamp")
    @JsonProperty("created_at")
    private LocalDateTime createdAt;

    /**
     * User or service who registered the definition.
     */
    @Schema(description = "Creator username or ID")
    @JsonProperty("created_by")
    private String createdBy;
}
