package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * Professor request to record a manual grade for an attempt (G09-HU40).
 *
 * @param score grade assigned by the professor (0–1000 inclusive)
 */
public record ManualGradeRequest(
        @NotNull
        @DecimalMin("0")
        @DecimalMax("1000")
        @JsonProperty("score")
        BigDecimal score) {
}
