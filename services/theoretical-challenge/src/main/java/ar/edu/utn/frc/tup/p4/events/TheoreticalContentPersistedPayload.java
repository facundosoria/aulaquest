package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload de {@code THEORETICAL_CONTENT_PERSISTED} (HU64): el contenido de un desafio
 * quedo completo, espejo de {@code PRACTICAL_CONTENT_PERSISTED} del G05.
 *
 * <p>Nunca lleva la consigna, las respuestas ni el criterio: el motor solo necesita
 * saber que el desafio ya se puede abrir. El {@code contentId} cumple el papel del
 * sha del commit del G05: identifica un contenido inmutable.</p>
 *
 * @param challengeId el desafio del motor
 * @param contentId   el contenido compuesto para ese desafio
 */
public record TheoreticalContentPersistedPayload(@JsonProperty("challenge_id") String challengeId,
                                                 @JsonProperty("content_id") String contentId) {
}
