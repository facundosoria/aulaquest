package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * Página de progreso de desafíos en un curso (G09-HU10).
 *
 * @param courseId identificador del curso
 * @param studentId identificador del alumno
 * @param content progreso en cada desafío
 * @param page número de página actual
 * @param size cantidad de elementos por página
 * @param totalElements total de elementos
 * @param totalPages total de páginas
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Respuesta paginada del progreso del alumno en los desafios del curso")
public record CourseProgressPageResponse(
        @Schema(description = "Identificador del curso")
        @JsonProperty("course_id")
        UUID courseId,
        @Schema(description = "Identificador del alumno")
        @JsonProperty("student_id")
        UUID studentId,
        @Schema(description = "Lista de progreso en cada desafio")
        List<StudentChallengeProgressResponse> content,
        @Schema(description = "Numero de pagina actual")
        int page,
        @Schema(description = "Cantidad de elementos por pagina")
        int size,
        @Schema(description = "Total de elementos")
        @JsonProperty("total_elements")
        long totalElements,
        @Schema(description = "Total de paginas")
        @JsonProperty("total_pages")
        int totalPages
) {
}
