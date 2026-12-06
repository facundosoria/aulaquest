package ar.edu.utn.frc.tup.p4.dtos.integrity.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Página de evaluaciones que requieren revisión de integridad (HU115).
 * @param items evaluaciones alertadas de la página
 * @param page página base cero
 * @param size cantidad máxima por página
 * @param total cantidad total de evaluaciones
 */
public record IntegrityReviewPage(
        List<IntegrityReviewRow> items,
        int page,
        int size,
        long total) {

    /** Una evaluación alertada; el nombre solo se resuelve porque hay una sospecha (HU115).
     * @param evaluationId identificador de la evaluación
     * @param contentId identificador del contenido
     * @param challengeId desafío del contenido; el front resuelve su título con el motor
     * @param attemptLabel número de intento para mostrar
     * @param submittedAt instante de entrega
     * @param openFlags cantidad de alertas abiertas
     * @param flaggedQuestions cantidad de preguntas alertadas
     * @param studentName nombre público del alumno, o null si Usuarios no responde
     */
    public record IntegrityReviewRow(
            @JsonProperty("evaluation_id") UUID evaluationId,
            @JsonProperty("content_id") UUID contentId,
            @JsonProperty("challenge_id") UUID challengeId,
            @Schema(description = "Número del intento del alumno en el desafío: su orden de entrega entre todas las "
                    + "versiones del desafío, no el attempt_number del despacho", example = "Intento 2")
            @JsonProperty("attempt_label") String attemptLabel,
            @JsonProperty("submitted_at") Instant submittedAt,
            @JsonProperty("open_flags") long openFlags,
            @JsonProperty("flagged_questions") long flaggedQuestions,
            @Schema(description = "Nombre público, solo visible ante una sospecha de integridad", nullable = true)
            @JsonProperty("student_name") String studentName) {
    }
}
