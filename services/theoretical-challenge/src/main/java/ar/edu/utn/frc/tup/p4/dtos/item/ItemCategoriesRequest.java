package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * HU110 - El conjunto completo de categorias de una pregunta.
 *
 * @param categoryIds las categorias del profesor; vacia deja la pregunta sin categoria
 */
public record ItemCategoriesRequest(
        @Schema(description = "Reemplaza todas las categorias de la pregunta. Vacia la deja sin categoria; las "
                + "repetidas se toman una vez; hasta 20.", example = "[1, 2]")
        @NotNull(message = "item.category_ids.required")
        @JsonProperty("category_ids")
        List<@NotNull(message = "item.category_ids.required") Long> categoryIds) {
}
