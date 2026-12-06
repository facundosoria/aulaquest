package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryLinkEntity;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryPlace;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryTag;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * HU110 - Las asociaciones entre las preguntas del banco y las categorias de su profesor.
 */
@Repository
public interface ItemCategoryLinkRepository
        extends NoDeleteRepository<ItemCategoryLinkEntity, ItemCategoryLinkEntity.Key> {

    /**
     * Todas las asociaciones de una pregunta, tambien las quitadas, para reactivarlas en vez de duplicarlas.
     *
     * @param itemId la pregunta
     * @return sus asociaciones, vivas o no
     */
    List<ItemCategoryLinkEntity> findAllByItemId(Long itemId);

    /**
     * Las categorias vivas de varias preguntas en una sola consulta, por nombre.
     *
     * <p>Es la lectura en lote del listado: una consulta por pagina, no una por pregunta.</p>
     *
     * <p>BAN-07: salen solo las categorias del curso de cada pregunta, las mismas para todos sus docentes. Es el
     * mismo predicado del filtro "Sin categoria" de {@code ItemRepository.BANK_FILTER}: una pregunta sin
     * etiquetas siempre aparece en "Sin categoria".</p>
     *
     * @param itemIds las preguntas de la pagina
     * @return una fila por pregunta y categoria
     */
    @Query("select new ar.edu.utn.frc.tup.p4.models.ItemCategoryTag(l.itemId, c.id, c.name) "
            + "from ItemCategoryLinkEntity l, ItemCategoryEntity c, ItemEntity i "
            + "where c.id = l.categoryId and i.id = l.itemId and l.itemId in :itemIds "
            + "and c.courseCohortId = i.courseCohortId "
            + "and l.deletedAt is null and c.deletedAt is null "
            + "order by lower(c.name), c.id")
    List<ItemCategoryTag> findTagsOf(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Las categorias vivas de varias preguntas con el nombre de su padre, en una sola consulta: primero las
     * subcategorias, despues por nombre. Una subcategoria cuyo padre esta borrado no aparece, como en el banco.
     *
     * @param itemIds las preguntas
     * @return una fila por pregunta y categoria
     */
    @Query("select new ar.edu.utn.frc.tup.p4.models.ItemCategoryPlace(l.itemId, c.name, p.name) "
            + "from ItemCategoryLinkEntity l join ItemCategoryEntity c on c.id = l.categoryId "
            + "join ItemEntity i on i.id = l.itemId "
            + "left join ItemCategoryEntity p on p.id = c.parentId and p.deletedAt is null "
            + "where l.itemId in :itemIds and c.courseCohortId = i.courseCohortId "
            + "and l.deletedAt is null and c.deletedAt is null and (c.parentId is null or p.id is not null) "
            + "order by case when c.parentId is null then 1 else 0 end, lower(c.name), c.id")
    List<ItemCategoryPlace> findPlacesOf(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Quita todas las asociaciones vivas de una categoria que se borra y, BAN-07, las de sus subcategorias.
     * Las preguntas no cambian.
     *
     * @param categoryId la categoria borrada
     * @param deletedAt  el instante de la baja
     * @return cuantas asociaciones se quitaron
     */
    @Modifying
    @Query("update ItemCategoryLinkEntity l set l.deletedAt = :deletedAt where l.deletedAt is null "
            + "and (l.categoryId = :categoryId or l.categoryId in "
            + "(select c.id from ItemCategoryEntity c where c.parentId = :categoryId))")
    int markDeletedByCategory(@Param("categoryId") Long categoryId, @Param("deletedAt") Instant deletedAt);
}
