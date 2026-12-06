package ar.edu.utn.frc.tup.p4.dtos.courses;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: un participante de {@code GET /api/course/course-cohorts/{id}/participants}.
 *
 * <p>Solo importan {@code user_id}, {@code role} y {@code groups}. Cursos llena {@code groups} para los alumnos.</p>
 *
 * @param userId el usuario, el mismo id que usa la plataforma
 * @param role   el rol en la cohorte ({@code STUDENT}, {@code PROFESSOR}, ...)
 * @param groups los grupos del participante, o null
 */
public record CohortParticipantResponse(@JsonProperty("user_id") UUID userId,
                                        @JsonProperty("role") String role,
                                        @JsonProperty("groups") List<CohortGroupResponse> groups) {
}
