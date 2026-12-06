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
 * Payload de {@code CHALLENGE_ARCHIVED} (producer {@code tema-03-challenges-service},
 * topic {@code challenges.events}; issue #286 de G09): el Motor dio de baja un
 * desafío publicado (T-32.1). Roadmap solo necesita {@code challenge_id}.
 * @param challengeId desafío archivado
 * @param archivedAt cuándo se archivó
 * @param performedByUserId quién lo archivó; opcional
 * @param unknownFields campos del payload no modelados
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeArchivedPayload(
        @JsonProperty("challenge_id") @NotNull UUID challengeId,
        @JsonProperty("archived_at")
        @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant archivedAt,
        @JsonProperty("performed_by_user_id") UUID performedByUserId,
        @JsonAnySetter Map<String, Object> unknownFields
) {

    /** Constructor compacto para garantizar mapa no nulo. */
    public ChallengeArchivedPayload {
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
