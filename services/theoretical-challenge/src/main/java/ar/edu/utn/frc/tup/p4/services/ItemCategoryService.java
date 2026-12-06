package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategorySummary;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HU110 - Las categorias del banco de preguntas y sus asociaciones.
 *
 * <p>BAN-07: toda categoria es de un curso, como su banco (HU111): la ve todo docente del curso y la cambia quien
 * escribe en el, sin importar quien la creo. Un curso tiene hasta 100 de primer nivel y cada una hasta 20
 * subcategorias (un solo nivel). Para quien no puede verla, una categoria
 * responde igual que una inexistente (404), como una pregunta ajena (HU11, D8).</p>
 */
public interface ItemCategoryService {

    /**
     * Las categorias del curso, de todos sus docentes, con cuantas preguntas tiene cada una.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId el profesor
     * @param cohortId BAN-07: el curso
     * @return las categorias por nombre
     */
    List<ItemCategoryResponse> list(UUID organizationId, String authorId, UUID cohortId);

    /**
     * Crea una categoria del curso, o una subcategoria de otra de primer nivel del mismo curso.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param name     el nombre ya recortado
     * @param authorId el profesor
     * @param cohortId BAN-07: el curso
     * @param parentId BAN-07: la categoria padre, o {@code null} para una de primer nivel
     * @return la categoria creada, sin preguntas
     */
    ItemCategoryResponse create(UUID organizationId, String name, String authorId, UUID cohortId, Long parentId);

    /**
     * Renombra una categoria que el profesor puede cambiar.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param name       el nombre nuevo ya recortado
     * @param authorId   el profesor
     * @return la categoria renombrada con su cantidad de preguntas
     */
    ItemCategoryResponse rename(UUID organizationId, Long categoryId, String name, String authorId);

    /**
     * Borra una categoria que el profesor puede cambiar y quita sus asociaciones; las preguntas no cambian.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param authorId   el profesor
     */
    void delete(UUID organizationId, Long categoryId, String authorId);

    /**
     * Reemplaza las categorias de una pregunta del banco sin crear una version nueva.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta del banco, que el profesor puede cambiar
     * @param categoryIds el conjunto completo; vacio la deja sin categoria
     * @param authorId    el profesor
     * @return las categorias que quedaron, por nombre
     */
    List<ItemCategorySummary> assign(UUID organizationId, Long itemId, List<Long> categoryIds, String authorId);

    /**
     * Pone las categorias de una pregunta recien creada, que ya se sabe del profesor.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta nueva
     * @param categoryIds las categorias elegidas en el alta
     * @param authorId    el profesor
     * @param cohortId    BAN-07: el curso de la pregunta
     */
    void assignToNewItem(UUID organizationId, Long itemId, List<Long> categoryIds, String authorId, UUID cohortId);

    /**
     * Falla con 404 si el profesor no puede filtrar el banco por la categoria: tiene que ser del curso que lista.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param authorId   el profesor
     * @param cohortId   el curso que se lista, o {@code null}
     */
    void requireVisible(UUID organizationId, Long categoryId, String authorId, UUID cohortId);

    /**
     * Las categorias vivas de varias preguntas, en una sola consulta.
     *
     * <p>BAN-07: las del curso de cada pregunta, las mismas para todos sus docentes.</p>
     *
     * @param itemIds las preguntas
     * @return las categorias de cada pregunta por nombre; una pregunta sin categorias no aparece
     */
    Map<Long, List<ItemCategorySummary>> categoriesOf(Collection<Long> itemIds);
}
