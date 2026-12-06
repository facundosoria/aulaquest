package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body of a course override validation: the candidate value to check.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Candidate value to validate against a course parameter definition.")
public class ValidateParameterRequestDto {

    /**
     * Candidate value. Free JSON (number, text, array or object).
     */
    @Schema(description = "Candidate value. Free JSON shape depending on the parameter", example = "5")
    private Object value;
}
