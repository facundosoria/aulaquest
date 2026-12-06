package ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Calibration status of the active evaluator model (HU07): its last run as
 * T07 reports it, next to the PAR-14 tolerance the Backoffice governs.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActiveModelCalibrationDto {

    /**
     * Model name at the provider ({@code model_id} of T07), not the
     * deployment UUID. Null when T07 omits it.
     */
    @JsonProperty("model_id")
    private String modelId;

    /** Most recent run of the active model; null when it never ran. */
    private CalibrationRunSummaryDto run;

    /** PAR-14 tolerance in force. */
    private CalibrationToleranceDto tolerance;
}
