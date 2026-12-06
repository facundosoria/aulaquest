package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import ar.edu.utn.frc.tup.p4.models.SharingScope;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * HU89 - La publicacion activa de una pregunta del banco.
 *
 * @param itemId    la pregunta
 * @param sharingId la publicacion; cambia si se retira y se vuelve a publicar
 * @param sharedAt  cuando se publico, en UTC
 * @param sharingScope HU112: who sees the publication
 */
@Schema(description = "Publicacion de una pregunta en el catalogo")
public record ItemSharingResponse(
        @JsonProperty("item_id") Long itemId,
        @JsonProperty("sharing_id") UUID sharingId,
        @JsonProperty("shared_at") Instant sharedAt,
        @Schema(description = "Quien ve la publicacion: la organizacion del autor o todas")
        @JsonProperty("sharing_scope") SharingScope sharingScope) {
}
