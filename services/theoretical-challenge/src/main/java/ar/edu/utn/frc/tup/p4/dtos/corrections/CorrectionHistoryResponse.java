package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * CI-76 - Marcas temporales con Instant serializadas como ISO-8601.
 * CI-69 - Puntajes con BigDecimal y 2 decimales.
 *
 * <p>Registro inmutable del historial de correccion manual (HU34-CA1, CA3 / Task #4797).
 * Muestra quien corrigio o modifico la nota, cuando, la nota previa, la nueva y el motivo.</p>
 *
 * @param id                  identificador unico de la fila de auditoria
 * @param manualCorrectionId  identificador anonimo de la correccion manual
 * @param teacherId           profesor que realizo la correccion
 * @param previousPoints      nota previa (null en la primera correccion)
 * @param newPoints           nueva nota asignada
 * @param reason              motivo del cambio o correccion
 * @param createdAt           instante en que se registro la correccion
 * @param suggestionCorrect   HU91-CA2: si la sugerencia original era correcta, o {@code null} sin sugerencia
 * @param suggestionReason    HU91-CA2: el motivo de la sugerencia original
 * @param suggestedPoints     HU91-CA2: el puntaje que sugeria
 */
@Schema(description = "Registro de auditoria del historial de correccion manual")
public record CorrectionHistoryResponse(

        @Schema(description = "Identificador unico de la fila de historial", example = "1")
        @JsonProperty("id")
        Long id,

        @Schema(description = "Identificador anonimo de la correccion manual", example = "5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58")
        @JsonProperty("manual_correction_id")
        UUID manualCorrectionId,

        @Schema(description = "Profesor que realizo la correccion", example = "42")
        @JsonProperty("teacher_id")
        String teacherId,

        @Schema(description = "Nota previa asignada; null si es la primera correccion", example = "60.00")
        @JsonProperty("previous_points")
        BigDecimal previousPoints,

        @Schema(description = "Nueva nota asignada", example = "75.00")
        @JsonProperty("new_points")
        BigDecimal newPoints,

        @Schema(description = "Motivo de la correccion o modificacion", example = "Se contemplo el desarrollo del punto 3")
        @JsonProperty("reason")
        String reason,

        @Schema(description = "Instante en que se registro la correccion")
        @JsonProperty("created_at")
        Instant createdAt,

        @Schema(description = "HU91: si la sugerencia que tenia el profesor al decidir era correcta; null sin "
                + "sugerencia", nullable = true, example = "true")
        @JsonProperty("suggestion_correct")
        Boolean suggestionCorrect,

        @Schema(description = "HU91: motivo de la sugerencia original; REVIEW si es un motivo nuevo del Tema 07",
                nullable = true, example = "FULL_COVERAGE")
        @JsonProperty("suggestion_reason")
        ReviewReason suggestionReason,

        @Schema(description = "HU91: puntaje que sugeria", nullable = true, example = "25.00")
        @JsonProperty("suggested_points")
        BigDecimal suggestedPoints) {
}
