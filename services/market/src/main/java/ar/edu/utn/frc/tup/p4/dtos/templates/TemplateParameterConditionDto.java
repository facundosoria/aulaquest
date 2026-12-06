package ar.edu.utn.frc.tup.p4.dtos.templates;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data transfer object describing the condition under which a template
 * parameter applies, as a reference to another parameter and its value.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Condition under which a template parameter applies")
public class TemplateParameterConditionDto {

    /**
     * Key of the parameter this condition depends on.
     */
    @Schema(description = "Parameter the condition depends on", example = "boostMode")
    private String parameter;

    /**
     * Value that parameter must hold for the condition to be met.
     */
    @Schema(description = "Value the parameter must hold", example = "TTL")
    private String value;
}
