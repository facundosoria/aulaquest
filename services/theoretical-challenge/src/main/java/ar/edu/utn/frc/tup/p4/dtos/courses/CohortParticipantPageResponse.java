package ar.edu.utn.frc.tup.p4.dtos.courses;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Etapa 1 de la audiencia: una pagina de {@code GET /api/course/course-cohorts/{id}/participants}, con la
 * paginacion de {@code CohortParticipantPageResponseDto} de {@code tpi-course} (pagina base cero).
 *
 * @param content    los participantes de la pagina
 * @param totalPages cuantas paginas hay en total
 */
public record CohortParticipantPageResponse(@JsonProperty("content") List<CohortParticipantResponse> content,
                                            @JsonProperty("total_pages") Integer totalPages) {
}
