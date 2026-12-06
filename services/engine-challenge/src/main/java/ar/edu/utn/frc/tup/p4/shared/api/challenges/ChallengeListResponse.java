package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Página de desafíos (listado propio de profesor).
 *
 * @param content lista de desafíos
 * @param page número de página actual
 * @param size cantidad de elementos por página
 * @param totalElements total de elementos
 * @param totalPages total de páginas
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Respuesta paginada del listado de desafíos")
public record ChallengeListResponse(
        @Schema(description = "Lista de desafíos")
        List<ChallengeResponse> content,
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
