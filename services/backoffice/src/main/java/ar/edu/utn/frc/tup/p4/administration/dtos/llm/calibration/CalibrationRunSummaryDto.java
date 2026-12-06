package ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Summary of one institutional calibration run of T07. Every field is
 * optional in T07, so any of them may be null.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CalibrationRunSummaryDto {

    /** Run id in T07. */
    @JsonProperty("run_id")
    private String runId;

    /**
     * State as T07 sent it (QUEUED, RUNNING, PASSED, FAILED, CANCELLED,
     * EXPIRED). It is the verdict: nothing is recomputed here.
     */
    private String state;

    /** Mean absolute error; null until the run ends or on a technical fail. */
    @JsonProperty("mae_final")
    private BigDecimal maeFinal;

    /** Largest error of a single case; null until the run ends. */
    @JsonProperty("max_individual_error")
    private BigDecimal maxIndividualError;

    /** Instant the run ended, as T07 sent it; null while it runs. */
    @JsonProperty("finished_at")
    private String finishedAt;
}
