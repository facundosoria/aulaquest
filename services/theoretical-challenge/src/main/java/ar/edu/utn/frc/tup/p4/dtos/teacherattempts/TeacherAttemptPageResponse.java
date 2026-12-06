package ar.edu.utn.frc.tup.p4.dtos.teacherattempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * D22 - Una pagina de las entregas de un contenido del profesor, de la mas nueva a la mas vieja.
 *
 * <p>Contrato propio en vez del {@code Page} de Spring Data, igual que {@code ContentPageResponse}.</p>
 *
 * @param items         las entregas de esta pagina
 * @param page          la pagina pedida, desde 0
 * @param size          el tamano de pagina pedido
 * @param totalElements cuantas entregas hay en total
 * @param totalPages    cuantas paginas hay en total
 */
@Schema(description = "Pagina de las entregas de un contenido del profesor (D22)")
public record TeacherAttemptPageResponse(
        List<TeacherAttemptSummary> items,
        int page,
        int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
