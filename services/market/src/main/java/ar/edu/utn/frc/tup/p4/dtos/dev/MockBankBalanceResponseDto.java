package ar.edu.utn.frc.tup.p4.dtos.dev;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Mock Bank balance of the caller in one course (dev-only endpoints).
 *
 * @param studentId identifier of the caller
 * @param courseId course the balance belongs to
 * @param balance coins currently available, {@code null} when unlimited
 * @param unlimited {@code true} when the student has no finite balance
 */
@Schema(description = "Saldo del Banco simulado del usuario autenticado en un curso")
public record MockBankBalanceResponseDto(
        @Schema(description = "Identificador del usuario autenticado", example = "usr-student-001")
        @JsonProperty("student_id") String studentId,
        @Schema(description = "Identificador del curso", example = "COURSE_PROG4_2026")
        @JsonProperty("course_id") String courseId,
        @Schema(description = "Monedas disponibles; null si no hay saldo finito", example = "100")
        BigDecimal balance,
        @Schema(description = "true si el alumno no tiene un saldo finito", example = "false")
        boolean unlimited) {
}
