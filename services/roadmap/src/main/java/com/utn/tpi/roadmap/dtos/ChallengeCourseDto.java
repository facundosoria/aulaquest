package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Curso y nodo que tienen asignado un desafío (#216).
 * Wire en snake_case según la convención de la plataforma.
 *
 * @param courseId curso o cohorte
 * @param nodeId nodo del roadmap
 */
public record ChallengeCourseDto(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("node_id") UUID nodeId
) {
}
