package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** @param attemptId attempt identifier
 * @param tipo challenge type
 * @param contenidoReferencia answer reference
 * @param idempotencyKey request idempotency key
 */
public record CorrectionRequest(
        @JsonProperty("intento_id")
        @NotNull
        UUID attemptId,
        @NotBlank
        String tipo,
        @JsonProperty("contenido_referencia")
        @NotBlank
        String contenidoReferencia,
        @JsonProperty("clave_idempotencia")
        @NotBlank
        String idempotencyKey) {
}
