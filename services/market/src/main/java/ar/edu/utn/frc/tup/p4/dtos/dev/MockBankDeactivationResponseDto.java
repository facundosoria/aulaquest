package ar.edu.utn.frc.tup.p4.dtos.dev;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of a simulated account deactivation in the mock Bank (dev-only
 * endpoints, US-9472 T06).
 *
 * @param studentId identifier of the caller
 * @param courseId course of the deactivated account
 * @param releasedHoldIds holds released by the deactivation, empty if none
 * @param balance coins available after the release, {@code null} if unlimited
 * @param unlimited {@code true} when the student has no finite balance
 */
@Schema(description = "Resultado de simular la baja del usuario autenticado en un curso del Banco simulado")
public record MockBankDeactivationResponseDto(
        @Schema(description = "Identificador del usuario autenticado", example = "usr-student-001")
        @JsonProperty("student_id") String studentId,
        @Schema(description = "Identificador del curso", example = "COURSE_PROG4_2026")
        @JsonProperty("course_id") String courseId,
        @Schema(description = "Holds pendientes que se liberaron con ACCOUNT_DEACTIVATED",
                example = "[\"hld-mock-42\"]")
        @JsonProperty("released_hold_ids") List<String> releasedHoldIds,
        @Schema(description = "Monedas disponibles después de liberar; null si no hay saldo finito", example = "100")
        BigDecimal balance,
        @Schema(description = "true si el alumno no tiene un saldo finito", example = "false")
        boolean unlimited) {
}
