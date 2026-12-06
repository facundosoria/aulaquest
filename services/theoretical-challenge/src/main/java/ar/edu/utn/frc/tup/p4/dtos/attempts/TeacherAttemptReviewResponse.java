package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * D22 - Revision docente de un intento entregado. Comparte el desglose de HU74 y agrega la nota
 * vigente, la marca del ultimo ajuste total, su historial y las alertas de HU115.
 *
 * @param attemptId intento entregado
 * @param status estado de la correccion
 * @param grade nota de la revision de HU74
 * @param gradeScale escala de presentacion
 * @param answersRevealed indica que la clave esta disponible para el profesor
 * @param questions respuestas y puntajes por pregunta
 * @param effectiveGrade nota total vigente, si existe
 * @param manuallyAdjusted indica si la ultima rectificacion fue un ajuste total
 * @param rectifications historial de rectificaciones, en orden de revision
 * @param integrityFlags alertas activas del intento
 * @param corrections    una referencia por pregunta corregida a mano; vacia si el intento no tiene ninguna
 */
@Schema(description = "Revision del intento entregado para el profesor autor del contenido")
public record TeacherAttemptReviewResponse(
        @JsonProperty("attempt_id") UUID attemptId,
        AttemptResultStatus status,
        @Schema(types = {SchemaTypes.NUMBER, SchemaTypes.NULL},
                description = "Nota de la revision; null si el intento todavia no tiene una nota vigente")
        BigDecimal grade,
        @JsonProperty("grade_scale") int gradeScale,
        @JsonProperty("answers_revealed") boolean answersRevealed,
        List<AttemptReviewQuestion> questions,
        @Schema(types = {SchemaTypes.NUMBER, SchemaTypes.NULL},
                description = "DOC-01: nota total vigente; null si no la hay, si el Motor la rechazo o si vencio")
        @JsonProperty("effective_grade") BigDecimal effectiveGrade,
        @JsonProperty("manually_adjusted") boolean manuallyAdjusted,
        List<GradeRectificationResponse> rectifications,
        @JsonProperty("integrity_flags") List<IntegrityReviewDetail.Flag> integrityFlags,
        List<ManualCorrectionRef> corrections) {

    /**
     * La correccion manual de una pregunta del intento: la pregunta de la version y el id con que el
     * profesor la califica ({@code POST /corrections/{id}}).
     *
     * @param itemVersionId la version de la pregunta, la misma que trae cada pregunta de la revision
     * @param correctionId  la correccion manual de esa pregunta en la cola
     */
    @Schema(description = "Correccion manual de una pregunta del intento")
    public record ManualCorrectionRef(
            @JsonProperty("item_version_id") Long itemVersionId,
            @JsonProperty("correction_id") UUID correctionId) {
    }
}
