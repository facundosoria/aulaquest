package ar.edu.utn.frc.tup.p4.dtos.appeals;

import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU122 - Una apelacion como la ve el alumno que la hizo.
 *
 * @param appealId        la apelacion
 * @param itemVersionId   la pregunta apelada, la misma version que trae la revision del intento
 * @param status          en que punto esta
 * @param reason          el motivo del alumno
 * @param previousPoints  el puntaje al apelar, sobre 100
 * @param newPoints       el puntaje nuevo, solo si se modifico
 * @param teacherResponse la respuesta del docente, solo resuelta
 * @param createdAt       cuando apelo
 * @param resolvedAt      cuando se resolvio
 */
@Schema(description = "Una apelacion del alumno")
public record AppealResponse(
        @Schema(description = "Identificador de la apelacion") @JsonProperty("appeal_id") UUID appealId,
        @Schema(description = "Version de la pregunta apelada") @JsonProperty("item_version_id") Long itemVersionId,
        @Schema(description = "PENDING, UPHELD (se mantuvo) o MODIFIED (se modifico)") AppealStatus status,
        @Schema(description = "Motivo del alumno") String reason,
        @Schema(description = "Puntaje al apelar, sobre 100", example = "10.00")
        @JsonProperty("previous_points") BigDecimal previousPoints,
        @Schema(description = "Puntaje nuevo sobre 100; solo con MODIFIED",
                types = {SchemaTypes.NUMBER, SchemaTypes.NULL}, example = "20.00")
        @JsonProperty("new_points") BigDecimal newPoints,
        @Schema(description = "Respuesta del docente; null mientras esta PENDING", types = {SchemaTypes.STRING, SchemaTypes.NULL})
        @JsonProperty("teacher_response") String teacherResponse,
        @Schema(description = "Cuando se apelo") @JsonProperty("created_at") Instant createdAt,
        @Schema(description = "Cuando se resolvio; null mientras esta PENDING", types = {SchemaTypes.STRING, SchemaTypes.NULL})
        @JsonProperty("resolved_at") Instant resolvedAt) {
}
