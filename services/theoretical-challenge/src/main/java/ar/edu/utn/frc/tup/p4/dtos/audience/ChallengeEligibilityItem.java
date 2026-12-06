package ar.edu.utn.frc.tup.p4.dtos.audience;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * Etapa 1 de la audiencia: la elegibilidad de un desafio dentro de un pedido en lote.
 *
 * <p>Un desafio inexistente o de otra organizacion responde {@code eligible=false} con {@code reason=null}: la misma
 * respuesta para los dos casos, para no revelar si el desafio existe.</p>
 *
 * @param challengeId el desafio
 * @param eligible    si el alumno puede abrirlo
 * @param reason      {@code NOT_IN_AUDIENCE} si no puede por la audiencia; nulo si puede o si no existe
 */
@Schema(description = "Elegibilidad de un desafio")
public record ChallengeEligibilityItem(
        @Schema(description = "El desafio")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Si el alumno puede abrirlo")
        boolean eligible,
        @Schema(description = "NOT_IN_AUDIENCE si no puede por la audiencia; nulo si puede o si el desafio no existe",
                nullable = true)
        String reason) {
}
