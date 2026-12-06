package ar.edu.utn.frc.tup.p4.dtos.courses;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Etapa 1 de la audiencia: un grupo de {@code GET /api/course/course-cohorts/{id}/groups} y el grupo de cada
 * participante, con los campos de {@code CohortGroupDto} de {@code tpi-course} ({@code develop}).
 *
 * @param id             el grupo
 * @param courseCohortId la cohorte del grupo, para comprobar que es la que se pidio
 * @param name           el nombre del grupo
 */
public record CohortGroupResponse(@JsonProperty("id") UUID id,
                                  @JsonProperty("course_cohort_id") UUID courseCohortId,
                                  @JsonProperty("name") String name) {
}
