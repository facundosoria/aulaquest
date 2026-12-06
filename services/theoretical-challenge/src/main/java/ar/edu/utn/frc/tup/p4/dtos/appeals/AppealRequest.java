package ar.edu.utn.frc.tup.p4.dtos.appeals;

import ar.edu.utn.frc.tup.p4.models.AppealLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * HU122 - El alumno apela la nota de una pregunta abierta. El alumno es el que trae el gateway y la
 * pregunta se identifica por la ruta: el cuerpo solo lleva el motivo.
 *
 * @param reason por que apela, obligatorio, hasta 1000 puntos de codigo Unicode
 */
@Schema(description = "Apelacion de la nota de una pregunta abierta")
public record AppealRequest(
        @Schema(description = "Motivo de la apelacion, hasta 1000 puntos de codigo Unicode",
                example = "Mencione los tres conceptos que pide la consigna", maxLength = AppealLimits.REASON_MAX_CODE_POINTS)
        @NotBlank(message = "appeal.reason.required")
        @CodePointLength(max = AppealLimits.REASON_MAX_CODE_POINTS, message = "appeal.reason.too_long")
        @JsonProperty("reason")
        String reason) {
}
