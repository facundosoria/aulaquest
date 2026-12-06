package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.UUID;

/** @param autorizacionId authorization identifier
 * @param alumnoId student identifier
 * @param desafioId challenge identifier
 * @param emitidaEn issue time
 * @param expiraEn expiration time
 * @param firma authorization signature
 */
public record AttemptOpeningAuthorizationResponse(
        @JsonProperty("autorizacion_id")
        UUID autorizacionId,
        @JsonProperty("alumno_id")
        UUID alumnoId,
        @JsonProperty("desafio_id")
        UUID desafioId,
        @JsonProperty("emitida_en")
        OffsetDateTime emitidaEn,
        @JsonProperty("expira_en")
        OffsetDateTime expiraEn,
        String firma) {
}
