package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU110 - Una categoria del banco del curso, con cuantas preguntas tiene.
 *
 * <p>BAN-07: el listado es plano; una subcategoria trae el {@code parent_id} de su categoria.</p>
 *
 * @param id        identificador de la categoria
 * @param name      nombre de la categoria
 * @param itemCount cuantas preguntas vivas del banco estan en ella o en sus subcategorias
 * @param parentId  la categoria padre, o {@code null} si es de primer nivel
 */
public record ItemCategoryResponse(
        Long id,
        String name,
        @Schema(description = "Cuantas preguntas del banco (no dadas de baja) estan en esta categoria o en alguna "
                + "de sus subcategorias, sin repetir", example = "8")
        @JsonProperty("item_count")
        Long itemCount,
        @Schema(description = "BAN-07: la categoria padre si es una subcategoria; null en una de primer nivel",
                example = "3", nullable = true)
        @JsonProperty("parent_id")
        Long parentId) {
}
