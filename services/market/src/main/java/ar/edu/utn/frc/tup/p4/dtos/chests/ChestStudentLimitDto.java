package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

/**
 * Per-student chest limit as the student sees it, with the chests left in the
 * current period (US-12003, DEC-032).
 *
 * @param maxPerStudent maximum chests a student can buy within the period
 * @param period period the limit applies to
 * @param remainingInPeriod chests left in the period, from 0 to the maximum
 */
@Builder
@Schema(description = "Límite de cofres por alumno y cuántos le quedan en el período actual")
public record ChestStudentLimitDto(
        @JsonProperty("max_per_student")
        @Schema(description = "Cantidad máxima de cofres por alumno en el período", example = "2")
        Integer maxPerStudent,

        @JsonProperty("period")
        @Schema(description = "Período del límite: DAY, WEEK o COHORT (toda la cursada)", example = "WEEK")
        ChestLimitPeriod period,

        @JsonProperty("remaining_in_period")
        @Schema(description = "Cofres que el alumno todavía puede comprar en el período actual; entre 0 y el máximo",
                example = "1")
        Integer remainingInPeriod
) {

    /**
     * Keeps the remaining quota between zero and the maximum; below zero can
     * happen when the professor lowers the limit after the student bought.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestStudentLimitDto {
        if (remainingInPeriod != null) {
            remainingInPeriod = Math.max(0, remainingInPeriod);
            if (maxPerStudent != null) {
                remainingInPeriod = Math.min(maxPerStudent, remainingInPeriod);
            }
        }
    }
}
