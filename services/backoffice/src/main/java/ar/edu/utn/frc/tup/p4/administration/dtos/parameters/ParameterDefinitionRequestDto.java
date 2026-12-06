package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Request payload for registering a new dynamic parameter definition (SL-02).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Request body for creating a dynamic parameter definition")
public class ParameterDefinitionRequestDto {

    /**
     * Maximum character length allowed for parameter keys.
     */
    public static final int KEY_MAX_LENGTH = 50;

    /**
     * Maximum character length allowed for parameter names.
     */
    public static final int NAME_MAX_LENGTH = 100;

    /**
     * Maximum character length allowed for owner microservice identifier.
     */
    public static final int OWNER_MAX_LENGTH = 50;

    /**
     * Unique parameter key identifier.
     */
    @NotBlank(message = "param_key cannot be blank")
    @Size(max = KEY_MAX_LENGTH, message = "param_key must not exceed 50 characters")
    @Pattern(regexp = "^[a-zA-Z0-9_.-]+$", message = "param_key must contain only letters, digits, dots, dashes or underscores")
    @Schema(description = "Unique parameter key identifier", example = "t10.unit.characters_limit")
    @JsonProperty("param_key")
    private String paramKey;

    /**
     * Human-readable name.
     */
    @NotBlank(message = "name cannot be blank")
    @Size(max = NAME_MAX_LENGTH, message = "name must not exceed 100 characters")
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
    @Size(max = OWNER_MAX_LENGTH, message = "owner_microservice must not exceed 50 characters")
    @Pattern(regexp = "^(T01_USERS|T02_COURSES|T03_CHALLENGES|T05_PRACTICES|T07_LLM|T08_ACCOUNTING|T09_MARKET|T10_ROADMAP|T12_BACKOFFICE)$",
            message = "owner_microservice must be a supported microservice")
    @Schema(description = "Owning microservice", example = "T10_ROADMAP")
    @JsonProperty("owner_microservice")
    private String ownerMicroservice;

    /**
     * Parameter classification: COURSE or SYSTEM.
     */
    @NotBlank(message = "parameter_type cannot be blank")
    @Pattern(regexp = "^(COURSE|SYSTEM)$", message = "parameter_type must be either COURSE or SYSTEM")
    @Schema(description = "Parameter classification: COURSE (overridable) or SYSTEM (global)", example = "COURSE")
    @JsonProperty("parameter_type")
    private String parameterType;

    /**
     * Data type of the value.
     */
    @NotBlank(message = "value_type cannot be blank")
    @Pattern(
            regexp = "^(INTEGER|DECIMAL|BOOLEAN|STRING|OBJECT|ARRAY)$",
            message = "value_type must be INTEGER, DECIMAL, BOOLEAN, STRING, OBJECT or ARRAY"
    )
    @Schema(description = "Value data type", example = "INTEGER")
    @JsonProperty("value_type")
    private String valueType;

    /**
     * Optional validation rules (ranges, required keys, etc.).
     */
    @Schema(description = "Declarative validation rules (e.g. min, max, schema)")
    @JsonProperty("validation_rules")
    private Object validationRules;

    /**
     * Factory default value.
     */
    @NotNull(message = "default_value cannot be null")
    @Schema(description = "Initial factory default value", example = "250")
    @JsonProperty("default_value")
    private Object defaultValue;
}
