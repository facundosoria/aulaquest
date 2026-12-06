package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Mascota del alumno para el modo arcade (HU74).
 *
 * @param pet nombre de la mascota o null si no eligió
 * @param color variante específica si la admite o null
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.ALWAYS)
public record StudentPetDto(
        @JsonProperty("pet") String pet,
        @JsonProperty("color") String color
) {
}
