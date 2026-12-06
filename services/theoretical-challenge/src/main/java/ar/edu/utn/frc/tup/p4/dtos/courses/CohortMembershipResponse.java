package ar.edu.utn.frc.tup.p4.dtos.courses;

import ar.edu.utn.frc.tup.p4.models.CohortRole;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * HU23: lo que responde el Tema 02 a {@code GET /api/course/course-cohorts/{id}/membership?user_id=}.
 *
 * <p>Son los campos de {@code CohortMembershipResponseDto} en {@code tpi-course} ({@code develop},
 * {@code 25b876f}). Si el usuario no pertenece, Cursos responde 200 con {@code role} en null. Los campos
 * que no pueden faltar estan marcados como obligatorios: una respuesta sin ellos no se puede leer y
 * termina en 503 por {@code invalid_response}, nunca en un permiso supuesto. {@code required} solo exige
 * la clave, no el valor: un permiso en null lo rechaza {@code G02Client}, con el mismo 503.</p>
 *
 * @param courseCohortId la cohorte que respondio Cursos
 * @param cohortStatus   el estado de la cohorte ({@code DRAFT}, {@code ACTIVE} o {@code ARCHIVED})
 * @param role           el rol del usuario, o null si no pertenece
 * @param canRead        si puede leer
 * @param canWrite       si puede escribir
 */
public record CohortMembershipResponse(@JsonProperty(value = "course_cohort_id", required = true) UUID courseCohortId,
                                       @JsonProperty("cohort_status") String cohortStatus,
                                       CohortRole role,
                                       @JsonProperty(value = "can_read", required = true) Boolean canRead,
                                       @JsonProperty(value = "can_write", required = true) Boolean canWrite) {
}
