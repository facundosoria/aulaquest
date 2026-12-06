package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/**
 * HU65 CA1 - El motor abre un intento: espejo de {@code POST /api/practical-challenge/attempts}
 * del G05, con {@code theoretical_challenge_id} en lugar de {@code practicalChallengeId}. A
 * diferencia del G05, el cuerpo viaja en snake_case (skill snake-case-wire-java).
 *
 * @param attemptId              el intento del motor; pasa a ser la clave de todo lo demas
 * @param theoreticalChallengeId el desafio del motor; resuelve el contenido vigente (HU64)
 * @param studentId              el alumno dueno; solo se usa para validar X-User-Id (CI-75)
 * @param closesAt               opcional: el plazo del intento; despues no se guarda mas
 * @param correctionDeadlineHours required: Engine's persisted hours for manual correction after delivery
 * @param onTimeLimit            opcional (HU102): que hace el motor al vencer el plazo
 */
@Schema(description = "Apertura de un intento, la manda el motor con su token de servicio")
public record StartAttemptRequest(

        @Schema(description = "Identificador del intento en el motor", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        @NotNull(message = "falta el attempt_id")
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(description = "Desafio del motor", example = "8f14e45f-ceea-467a-9a36-dedd4b3b7e11")
        @NotNull(message = "falta el theoretical_challenge_id")
        @JsonProperty("theoretical_challenge_id")
        UUID theoreticalChallengeId,

        @Schema(description = "Alumno dueno del intento, el mismo id que trae X-User-Id", example = "7")
        @NotBlank(message = "falta el student_id")
        @JsonProperty("student_id")
        String studentId,

        @Schema(description = "Opcional: plazo del intento en UTC; despues no se guarda mas y la entrega congela lo guardado",
                example = "2026-09-27T15:00:00Z")
        @JsonProperty("closes_at")
        Instant closesAt,

        @Schema(description = "Requerido. Horas corridas que tiene el profesor para corregir después de la entrega, "
                + "de 1 a 720. Engine persiste este plazo y es la única fuente para el vencimiento de la corrección.",
                example = "72")
        @NotNull(message = "correction_deadline_hours: es obligatorio")
        @Min(value = ManualCorrectionDeadline.MIN_HOURS, message = "correction_deadline_hours va de 1 a 720")
        @Max(value = ManualCorrectionDeadline.MAX_HOURS, message = "correction_deadline_hours va de 1 a 720")
        @JsonProperty("correction_deadline_hours")
        Integer correctionDeadlineHours,

        @Schema(description = "Opcional (HU102): que hace el motor al vencer closes_at, tomado de la version del "
                + "desafio con la que se abre el intento. SUBMIT entrega lo guardado; MARK_LATE deja entregar tarde; "
                + "CLOSE cierra sin entrega", example = "SUBMIT")
        @JsonProperty("on_time_limit")
        OnTimeLimit onTimeLimit) {

    /**
     * Una apertura sin {@code on_time_limit}, como la manda el motor antes de HU102.
     *
     * @param attempt         el intento del motor
     * @param challenge       el desafio del motor
     * @param student         el alumno dueno
     * @param deadline        opcional: el plazo del intento
     * @param correctionHours required: hours persisted by Engine for manual correction
     */
    public StartAttemptRequest(final UUID attempt, final UUID challenge, final String student,
                               final Instant deadline, final Integer correctionHours) {
        this(attempt, challenge, student, deadline, correctionHours, null);
    }
}
