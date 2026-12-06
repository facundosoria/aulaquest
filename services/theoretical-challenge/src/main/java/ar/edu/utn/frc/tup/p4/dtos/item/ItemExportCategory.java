package ar.edu.utn.frc.tup.p4.dtos.item;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Una categoria de una pregunta exportada: la categoria y, si la pregunta esta en una subcategoria, la subcategoria.
 *
 * @param category    la categoria del banco
 * @param subcategory la subcategoria dentro de {@code category}, o {@code null}
 */
@Schema(description = "Una categoria de la pregunta en el banco")
public record ItemExportCategory(
        @Schema(description = "Categoria del banco", example = "Redes") String category,
        @Schema(description = "Subcategoria dentro de la categoria, o null", example = "TCP", nullable = true)
        String subcategory) {
}
