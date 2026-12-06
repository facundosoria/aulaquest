package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * CI-72 - Un contenido en el que se copio una pregunta del banco (HU50).
 *
 * <p>Es la respuesta al riesgo de la historia: el profesor puede esperar que
 * arreglar el banco arregle sus cuestionarios, y no pasa. Esta fila le dice cuales
 * tienen una copia y cual es, para que la edite ahi si hace falta.</p>
 *
 * @param contentId        el contenido que tiene la copia
 * @param challengeId      el desafio del motor al que pertenece ese contenido
 * @param copyItemId       el item de la copia: el que se edita con {@code PUT /items/{id}}
 * @param copiedVersionId  la version del banco que se copio al componer
 * @param composedAt       cuando se compuso el contenido
 */
@Schema(name = "ItemUsage", description = "HU50: un contenido que tiene una copia de la pregunta del banco")
public record ItemUsageResponse(
        @JsonProperty("content_id") UUID contentId,
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("copy_item_id") Long copyItemId,
        @JsonProperty("copied_version_id") Long copiedVersionId,
        @JsonProperty("composed_at") Instant composedAt) {
}
