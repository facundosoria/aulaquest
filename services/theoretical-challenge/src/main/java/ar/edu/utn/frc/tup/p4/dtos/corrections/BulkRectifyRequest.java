package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import org.hibernate.validator.constraints.CodePointLength;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Solicitud de rectificacion masiva de respuestas con nota asentada.
 *
 * @param contentId identificador del contenido que acota el alcance
 * @param questionId identificador de la pregunta del cuestionario (content_items.id)
 * @param correctionIds lista de identificadores anonimos de correccion a rectificar
 * @param mode modo de asignacion de nota (FULL_SCORE, ZERO, POINTS)
 * @param points nota a asignar cuando el modo es POINTS, o null en otros modos
 * @param reason motivo de la rectificacion, aplicado a todas las respuestas
 */
@Schema(description = "Solicitud de rectificacion masiva de respuestas con nota asentada")
public record BulkRectifyRequest(
        @Schema(description = "Identificador del contenido propio solicitado", requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "Identificador de la pregunta del cuestionario (content_items.id)",
                example = "101", requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("question_id")
        Long questionId,

        @ArraySchema(minItems = 1, arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                description = "Identificadores a rectificar; tope configurable por app.correction.bulk-max-size"))
        @JsonProperty("correction_ids")
        List<UUID> correctionIds,

        @Schema(description = "Modo de asignacion de nota", allowableValues = {"FULL_SCORE", "ZERO", "POINTS"},
                requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("mode")
        BulkRectifyMode mode,

        @Schema(description = "Nota entre 0 y el maximo de cada pregunta (solo con modo POINTS)", nullable = true, example = "10.00")
        @JsonProperty("points")
        BigDecimal points,

        @Schema(description = "Opcional: motivo de la rectificacion docente de hasta 2000 caracteres. Si esta vacio o solo tiene espacios, "
                + "se guarda como null y se envia al Motor el texto estandar", example = "Pregunta confusa anulada",
                maxLength = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS, requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @CodePointLength(max = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS, message = "reason: correction.reason.too_long")
        @JsonProperty("reason")
        String reason) {
}
