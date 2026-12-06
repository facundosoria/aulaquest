package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Detalle de un intento de un curso para revision docente.
 *
 * @param attemptId identificador unico del intento
 * @param studentId identificador del alumno
 * @param courseId identificador del curso
 * @param challengeId identificador del desafio
 * @param attemptNumber numero secuencial del intento
 * @param status estado del intento
 * @param startedAt fecha y hora de inicio
 * @param submittedAt fecha y hora de entrega
 * @param completedAt fecha y hora de finalizacion
 * @param durationMinutes tiempo empleado en minutos
 * @param score nota original obtenida o null
 * @param effectiveScore nota que cuenta, igual a la nota original, o null
 * @param verdict veredicto academico (PASSED, FAILED, PENDING o null)
 * @param late true si la entrega fue fuera de termino
 * @param closureReason motivo de cierre excepcional (TIMEOUT, etc.)
 * @param attemptReversal reversal of the settled attempt requested by staff, or null when not reversed
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Detalle de un intento del curso para revision docente")
public record CourseAttemptResponse(
        @Schema(description = "Identificador del intento")
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(description = "Identificador del alumno")
        @JsonProperty("student_id")
        UUID studentId,

        @Schema(description = "Identificador del curso")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Identificador del desafio")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Numero secuencial del intento")
        @JsonProperty("attempt_number")
        Integer attemptNumber,

        @Schema(description = "Estado del intento")
        AttemptStatus status,

        @Schema(description = "Fecha y hora de inicio")
        @JsonProperty("started_at")
        LocalDateTime startedAt,

        @Schema(description = "Fecha y hora de entrega")
        @JsonProperty("submitted_at")
        LocalDateTime submittedAt,

        @Schema(description = "Fecha y hora de finalizacion")
        @JsonProperty("completed_at")
        LocalDateTime completedAt,

        @Schema(description = "Tiempo empleado en minutos")
        @JsonProperty("duration_minutes")
        Long durationMinutes,

        @Schema(description = "Nota original obtenida, o null si esta pendiente o sin corregir")
        BigDecimal score,

        @Schema(description = "Nota que cuenta, igual a la nota original, o null si no aplica. "
                + "Deprecado: usar counted_score (#316)", deprecated = true)
        @JsonProperty("effective_score")
        BigDecimal effectiveScore,

        @Schema(description = "Veredicto academico (PASSED, FAILED, PENDING, o null)")
        AcademicResultStatus verdict,

        @Schema(description = "Entrega fuera de termino")
        Boolean late,

        @Schema(description = "Motivo de cierre excepcional (ej. TIMEOUT)")
        @JsonProperty("closure_reason")
        String closureReason,

        @Schema(description = "Reversal of the settled attempt requested by staff, or null when not reversed")
        @JsonProperty("attempt_reversal")
        AttemptReversalDetailResponse attemptReversal
) {
    /**
     * Score that counts, under the single name progress and the attempt result use (#316).
     *
     * @return the same value as {@code effective_score}
     */
    @JsonProperty("counted_score")
    @Schema(description = "Nota que cuenta; mismo valor que score y effective_score, "
            + "con el nombre unico que usan el progreso y la consulta del intento (#316)")
    public BigDecimal countedScore() {
        return effectiveScore;
    }
}
