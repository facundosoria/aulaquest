package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.BulkItemError;
import ar.edu.utn.frc.tup.p4.models.BulkItemStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Resultado individual de la rectificacion masiva para una respuesta.
 *
 * @param correctionId identificador anonimo de la correccion
 * @param status resultado del procesamiento (UPDATED, UNCHANGED, FAILED)
 * @param pointsObtained puntaje final asentado con 2 decimales, o null en caso de fallo
 * @param error codigo de error si fallo, o null si fue exitoso
 */
@Schema(description = "Resultado individual de una respuesta en la rectificacion masiva")
public record BulkRectifyItemResponse(
        @Schema(description = "Identificador anonimo de la respuesta")
        @JsonProperty("correction_id")
        UUID correctionId,

        @Schema(description = "Estado de la rectificacion", allowableValues = {"UPDATED", "UNCHANGED", "FAILED"})
        @JsonProperty("status")
        BulkItemStatus status,

        @Schema(description = "Puntaje obtenido con 2 decimales, o null en caso de fallo",
                types = {SchemaTypes.NUMBER, SchemaTypes.NULL}, example = "10.00")
        @JsonProperty("points_obtained")
        BigDecimal pointsObtained,

        @Schema(description = "Codigo de error en caso de fallo", nullable = true,
                allowableValues = {"EXPIRED", "NOT_FOUND", "INVALID_POINTS", "THEORY_CORRECTION_STATE_CONFLICT",
                    "THEORY_CORRECTION_INVALID_REQUEST", "RECALCULATION_PENDING", "TECHNICAL_FAILURE"})
        @JsonProperty("error")
        BulkItemError error) {

    /** Escala estandar de 2 decimales para puntajes. */
    private static final int POINTS_SCALE = 2;

    /**
     * Construye un resultado de actualizacion exitosa.
     *
     * @param id respuesta rectificada
     * @param points nuevo puntaje
     * @return resultado UPDATED
     */
    public static BulkRectifyItemResponse updated(final UUID id, final BigDecimal points) {
        return new BulkRectifyItemResponse(id, BulkItemStatus.UPDATED, points.setScale(POINTS_SCALE), null);
    }

    /**
     * Construye un resultado sin modificaciones (idempotente).
     *
     * @param id respuesta evaluada
     * @param points puntaje conservado
     * @return resultado UNCHANGED
     */
    public static BulkRectifyItemResponse unchanged(final UUID id, final BigDecimal points) {
        return new BulkRectifyItemResponse(id, BulkItemStatus.UNCHANGED, points.setScale(POINTS_SCALE), null);
    }

    /**
     * Construye un resultado fallido.
     *
     * @param id respuesta evaluada
     * @param error causa del fallo
     * @return resultado FAILED
     */
    public static BulkRectifyItemResponse failed(final UUID id, final BulkItemError error) {
        return new BulkRectifyItemResponse(id, BulkItemStatus.FAILED, null, error);
    }
}
