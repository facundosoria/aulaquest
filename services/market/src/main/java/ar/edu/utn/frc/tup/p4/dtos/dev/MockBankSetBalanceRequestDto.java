package ar.edu.utn.frc.tup.p4.dtos.dev;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/**
 * Request to set the caller's mock Bank balance to an exact value
 * (dev-only endpoints).
 *
 * @param courseId course whose balance is set
 * @param balance coins available from now on, zero or more
 */
@Schema(description = "Payload para fijar el saldo del Banco simulado")
public record MockBankSetBalanceRequestDto(
        @NotBlank(message = "El courseId es obligatorio")
        @Schema(description = "Identificador del curso", example = "COURSE_PROG4_2026",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("course_id") String courseId,
        @NotNull(message = "El balance es obligatorio")
        @PositiveOrZero(message = "El balance no puede ser negativo")
        @Schema(description = "Saldo disponible exacto", example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal balance) {
}
