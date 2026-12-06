package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU89 - Una copia de contenido confirmada, nueva o repetida. El motor verifica que
 * {@code challenge_id} y {@code author_id} sean los que pidio antes de darla por buena.
 *
 * @param challengeId el desafio destino, el {@code new_challenge_id} pedido
 * @param contentId   el contenido creado por la copia
 * @param authorId    el profesor dueno de la copia, el {@code target_professor_id} pedido
 */
@Schema(description = "Copia de contenido confirmada")
public record ContentCopyResponse(
        @Schema(description = "Desafio destino", example = "f3b2c5d4-0000-0000-8000-000000000002")
        @JsonProperty("challenge_id") UUID challengeId,
        @Schema(description = "Contenido creado por la copia", example = "a7a1b4c3-0000-0000-8000-000000000001")
        @JsonProperty("content_id") UUID contentId,
        @Schema(description = "Profesor dueno de la copia", example = "b6a1b4c3-0000-0000-8000-000000000001")
        @JsonProperty("author_id") String authorId) {
}
