package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Payload de {@code CHALLENGE_PUBLISHED} (producer {@code tema-03-challenges-service},
 * topic {@code challenges.events}): el Motor publicó un desafío que estaba en borrador.
 * Roadmap solo necesita {@code challenge_id}; la organización llega en el sobre.
 * @param challengeId desafío publicado
 * @param organizationId organización dueña del desafío; opcional, informativa
 * @param publishedAt cuándo se publicó
 * @param unknownFields campos del payload no modelados
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengePublishedPayload(
        @JsonProperty("challenge_id") @NotNull UUID challengeId,
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("published_at")
        @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant publishedAt,
        @JsonAnySetter Map<String, Object> unknownFields
) {

    /** Constructor compacto para garantizar mapa no nulo. */
    public ChallengePublishedPayload {
        if (unknownFields == null) {
            unknownFields = Map.of();
        }
    }

    /**
     * Valida la presencia del campo que Roadmap necesita para marcar los nodos.
     * No es dato del contrato: se excluye de Jackson.
     * @return true si {@code challengeId} está presente
     */
    @JsonIgnore
    public boolean isComplete() {
        return challengeId != null;
    }
}
