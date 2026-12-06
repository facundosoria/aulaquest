package ar.edu.utn.frc.tup.p4.dtos.appeals;

import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU122 - Lo que recibe el docente al resolver una apelacion.
 *
 * @param appealId       la apelacion
 * @param status         como quedo: UPHELD o MODIFIED
 * @param previousPoints el puntaje apelado, sobre 100
 * @param newPoints      el puntaje nuevo, solo con MODIFIED
 * @param resolvedAt     cuando se resolvio
 */
@Schema(description = "Apelacion resuelta")
public record ResolvedAppealResponse(
        @Schema(description = "Identificador de la apelacion") @JsonProperty("appeal_id") UUID appealId,
        @Schema(description = "UPHELD o MODIFIED") AppealStatus status,
        @Schema(description = "Puntaje apelado, sobre 100", example = "10.00")
        @JsonProperty("previous_points") BigDecimal previousPoints,
        @Schema(description = "Puntaje nuevo sobre 100; solo con MODIFIED",
                types = {SchemaTypes.NUMBER, SchemaTypes.NULL}, example = "20.00")
        @JsonProperty("new_points") BigDecimal newPoints,
        @Schema(description = "Cuando se resolvio") @JsonProperty("resolved_at") Instant resolvedAt) {
}
