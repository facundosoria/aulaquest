package ar.edu.utn.frc.tup.p4.dtos.dev;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to simulate that Accounting deactivated the caller's account in a
 * course (dev-only endpoints, US-9472 T06).
 *
 * @param courseId course whose account is deactivated
 */
@Schema(description = "Payload para simular la baja del usuario autenticado en un curso del Banco simulado")
public record MockBankDeactivationRequestDto(
        @NotBlank(message = "El courseId es obligatorio")
        @Schema(description = "Identificador del curso", example = "COURSE_PROG4_2026",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("course_id") String courseId) {
}
