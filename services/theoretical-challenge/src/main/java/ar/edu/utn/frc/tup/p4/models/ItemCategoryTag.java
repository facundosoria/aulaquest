package ar.edu.utn.frc.tup.p4.models;

/**
 * HU110 - Una categoria viva de una pregunta, como la lee el listado del banco en lote.
 *
 * @param itemId     la pregunta
 * @param categoryId la categoria
 * @param name       el nombre de la categoria
 */
public record ItemCategoryTag(Long itemId, Long categoryId, String name) {
}
