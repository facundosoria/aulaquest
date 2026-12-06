package ar.edu.utn.frc.tup.p4.dtos.audience;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: pedido de elegibilidad en lote. Un solo viaje para que el alumno sepa, de una vez, en
 * cuales desafios puede entrar.
 *
 * <p>El tope se cuenta sobre el pedido crudo, repetidos incluidos: 101 ids, aunque sean el mismo desafio, responden 400.
 * Dentro del tope, los repetidos se deduplican y la respuesta trae una entrada por desafio distinto.</p>
 *
 * @param challengeIds los desafios a consultar; hasta 100 en el pedido crudo, sin ids nulos
 */
@Schema(description = "Ids de desafios para consultar la elegibilidad del alumno en lote (maximo 100 en el pedido, "
        + "repetidos incluidos)")
public record ChallengeEligibilityBatchRequest(
        @Schema(description = "Ids de los desafios a consultar (maximo 100 en el pedido, repetidos incluidos)")
        @JsonProperty("challenge_ids")
        @NotNull
        @Size(max = ChallengeEligibilityBatchRequest.MAX_CHALLENGES)
        List<@NotNull UUID> challengeIds) {

    /** El tope de ids por pedido, contados antes de deduplicar. */
    public static final int MAX_CHALLENGES = 100;
}
