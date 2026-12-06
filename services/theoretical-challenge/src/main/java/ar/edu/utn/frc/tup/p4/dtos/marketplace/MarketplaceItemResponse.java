package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * HU89 - Una fila del catalogo de preguntas publicadas: la version vigente, como la veria un
 * alumno, sin la clave de correccion.
 *
 * @param itemId        la pregunta publicada
 * @param itemVersionId su version vigente, la que se copia
 * @param type          su tipo
 * @param statement     su enunciado
 * @param payload       lo visible, sin clave
 * @param authorId      el profesor que la publico; HU112: {@code null} when it belongs to another organization
 * @param sharingId     la publicacion
 * @param sharedAt      cuando se publico, en UTC
 * @param sharingScope  HU112: who sees the publication
 */
@Schema(description = "Pregunta publicada en el catalogo, sin la clave de correccion")
public record MarketplaceItemResponse(
        @JsonProperty("item_id") Long itemId,
        @JsonProperty("item_version_id") Long itemVersionId,
        ItemType type,
        String statement,
        @Schema(implementation = Object.class, description = "JSON visible sin criterio") JsonNode payload,
        @JsonProperty("author_id") String authorId,
        @JsonProperty("sharing_id") UUID sharingId,
        @JsonProperty("shared_at") Instant sharedAt,
        @Schema(description = "Quien ve la publicacion: la organizacion del autor o todas")
        @JsonProperty("sharing_scope") SharingScope sharingScope) {
}
