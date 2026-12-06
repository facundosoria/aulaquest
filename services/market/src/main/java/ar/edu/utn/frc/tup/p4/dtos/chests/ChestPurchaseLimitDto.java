package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.validation.RejectUnknownProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Optional per-student chest purchase limit (DEC-032), sent whole or not at all.
 *
 * @param maxPerStudent maximum chests a student can buy within the period
 * @param period period the limit applies to
 */
@RejectUnknownProperties
@Schema(description = "Límite de cofres por alumno; si no se envía no hay límite")
public record ChestPurchaseLimitDto(
        @NotNull
        @Positive
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("max_per_student")
        @Schema(description = "Cantidad máxima de cofres por alumno en el período", example = "2")
        Integer maxPerStudent,

        @NotNull
        @JsonProperty("period")
        @Schema(description = "Período del límite: DAY, WEEK o COHORT", example = "WEEK")
        ChestLimitPeriod period
) {
}
