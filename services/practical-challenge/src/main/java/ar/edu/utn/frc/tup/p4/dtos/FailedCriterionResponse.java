package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

/**
 * Student-safe explanation of a required grading criterion that was not met.
 *
 * @param criterionId unmet criterion, or {@code challenge_type_gate}
 * @param score score reached, or null when the criterion has none
 * @param minimum minimum score required, or null when it has none
 */
public record FailedCriterionResponse(
        @JsonProperty("criterion_id") String criterionId,
        @JsonProperty("score") BigDecimal score,
        @JsonProperty("minimum") BigDecimal minimum) {
}
