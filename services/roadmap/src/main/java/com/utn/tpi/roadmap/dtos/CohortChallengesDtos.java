package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * DTOs de los desafíos publicados de una cohorte. El wire es snake_case:
 * cada campo se fija con {@code @JsonProperty}.
 */
public interface CohortChallengesDtos {

    /**
     * Desafío publicado asignado en la cohorte.
     * @param challengeId identificador del desafío en el Motor
     * @param title título visible; null si el Motor no respondió
     */
    @Schema(name = "CohortChallengeItem", description = "Desafío publicado asignado en la cohorte")
    record CohortChallengeItem(
            @JsonProperty("challenge_id") UUID challengeId,
            @JsonProperty("title") String title) {
    }
}
