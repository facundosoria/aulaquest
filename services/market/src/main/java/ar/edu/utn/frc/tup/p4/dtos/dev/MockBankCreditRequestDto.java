package ar.edu.utn.frc.tup.p4.dtos.dev;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Request to add coins to the caller's mock Bank balance (dev-only endpoints).
 *
 * @param courseId course whose balance is credited
 * @param amount coins to add, strictly positive
 */
@Schema(description = "Payload para acreditar monedas al saldo del Banco simulado")
public record MockBankCreditRequestDto(
        @NotBlank(message = "El courseId es obligatorio")
        @Schema(description = "Identificador del curso", example = "COURSE_PROG4_2026",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("course_id") String courseId,
        @NotNull(message = "El amount es obligatorio")
        @Positive(message = "El amount debe ser mayor a cero")
        @Schema(description = "Monedas a sumar", example = "100", requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal amount) {
}
