package ar.edu.utn.frc.tup.p4.models;

/**
 * Una categoria viva de una pregunta con el nombre de su padre, como la escribe la exportacion.
 *
 * @param itemId     la pregunta
 * @param name       el nombre de la categoria o subcategoria
 * @param parentName el nombre de la categoria padre, o {@code null} si es de primer nivel
 */
public record ItemCategoryPlace(Long itemId, String name, String parentName) {
}
