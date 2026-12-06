package ar.edu.utn.frc.tup.p4.dtos.anonymization;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Una pagina del historial de ejecuciones de la anonimizacion (HU19, extra de la HU), de la mas
 * nueva a la mas vieja.
 *
 * <p>Tiene un contrato propio en vez de exponer el {@code Page} de Spring Data, igual que
 * {@code ContentPageResponse}: ese tipo viaja con metadata que no es parte del contrato.</p>
 *
 * @param items         las ejecuciones de esta pagina
 * @param page          la pagina pedida, desde 0
 * @param size          el tamano de pagina pedido
 * @param totalElements cuantas ejecuciones hay en total
 * @param totalPages    cuantas paginas hay en total
 */
@Schema(description = "Pagina del historial de ejecuciones de la anonimizacion")
public record AnonymizationRunPageResponse(
        List<AnonymizationRunResponse> items,
        int page,
        int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
