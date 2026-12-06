package ar.edu.utn.frc.tup.p4.dtos.templates;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.models.enums.ParameterType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * Data transfer object describing one parameter a professor configures
 * when curating an offer from a base template.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Configurable parameter of a base template and the values it accepts")
public class TemplateParameterDto {

    /**
     * Parameter key as used when publishing an offer: {@code coinPrice} sits at
     * the root of the request, every other parameter inside {@code configuration}.
     */
    @Schema(description = "Parameter key used when publishing an offer; coinPrice at the request root, "
            + "the rest inside configuration", example = "boostMode")
    private String name;

    /**
     * Plain-language label shown to the professor.
     */
    @Schema(description = "Plain-language label for the professor", example = "Modo de duración")
    private String label;

    /**
     * Kind of value the parameter accepts.
     */
    @Schema(description = "Kind of value the parameter accepts", example = "ENUM")
    private ParameterType type;

    /**
     * Whether the parameter must be provided whenever it applies.
     */
    @Schema(description = "Whether the parameter must be provided whenever it applies", example = "true")
    private boolean required;

    /**
     * Lowest accepted value for numeric parameters; absent for enum parameters.
     */
    @Schema(description = "Lowest accepted value for numeric parameters", example = "1")
    @JsonProperty("min_value")
    private BigDecimal minValue;

    /**
     * Accepted values for enum parameters; absent for numeric parameters.
     */
    @Schema(description = "Accepted values for enum parameters")
    @JsonProperty("allowed_values")
    private List<String> allowedValues;

    /**
     * Condition under which the parameter applies; null when it always applies.
     */
    @Schema(description = "Condition under which the parameter applies; null if it always applies")
    @JsonProperty("applies_when")
    private TemplateParameterConditionDto appliesWhen;
}
