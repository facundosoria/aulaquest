package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * HU60 CA1 - Una pagina del listado de contenidos propios del profesor, del
 * mas nuevo al mas viejo.
 *
 * <p>Se devuelve un contrato propio en vez de exponer directamente
 * {@code org.springframework.data.domain.Page}: ese tipo viaja con metadata de
 * Spring Data ({@code pageable}, {@code sort}) que no es parte del contrato
 * publico del microservicio.</p>
 *
 * @param items          los contenidos de esta pagina
 * @param page           la pagina pedida, desde 0
 * @param size           el tamano de pagina pedido
 * @param totalElements  cuantos contenidos tiene el profesor en total
 * @param totalPages     cuantas paginas hay en total
 */
@Schema(description = "Pagina del listado de contenidos del profesor")
public record ContentPageResponse(
        List<ContentSummaryResponse> items,
        int page,
        int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
