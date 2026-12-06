package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Course parameter default consumed by Courses (T02): the current global state
 * of the parameter plus the declarative constraints of its definition. The
 * parent fields (including {@code parameter_type}) are serialized as they are in
 * {@link ParameterResponseDto}.
 */
@Getter
@Setter
@NoArgsConstructor
@Schema(description = "Course parameter default: current global state plus the constraints of its definition.")
public class CourseParameterDefaultDto extends ParameterResponseDto {

    /**
     * Declarative constraints of the definition (min, max, schema) or null.
     */
    @Schema(description = "Declarative constraints of the parameter definition (min, max, schema), or null",
            example = "{\"min\": 1, \"max\": 10}")
    @JsonProperty("constraints")
    private Object constraints;

    /**
     * Lifecycle status of parameter definition (ACTIVE/DEPRECATED).
     */
    @Schema(description = "Lifecycle status of the parameter definition: ACTIVE or DEPRECATED",
            example = "ACTIVE")
    @JsonProperty("lifecycle_status")
    private String lifecycleStatus;
}
