package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.models.Biome;
import java.util.UUID;

/**
 * Mundo y sección de un desafío (HU74 Modo Arcade).
 *
 * @param challengeId identificador del desafío
 * @param sectionId identificador de la sección
 * @param courseId identificador del curso o cohorte
 * @param world bioma visual de la sección
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeWorldDto(
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("section_id") UUID sectionId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("world") Biome world
) {
}
