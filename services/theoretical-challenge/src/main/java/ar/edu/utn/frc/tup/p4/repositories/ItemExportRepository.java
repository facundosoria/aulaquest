package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;

/** HU114 - Una sola lectura acotada, sin historial ni copias internas de contenidos (CI-72). */
public interface ItemExportRepository extends NoDeleteRepository<ItemVersionEntity, Long> {
    /**
     * Lee hasta el limite mas uno para detectar exceso sin contar ni truncar el banco.
     * @param organizationId HU112: the caller's organization, filtered before the limit
     * @param authorId autor obligatorio para el banco personal; null solo si el servicio amplio el permiso
     * @param cohortId curso autorizado, o null
     * @param categoryId categoria validada, o null; BAN-07: incluye las preguntas de sus subcategorias
     * @param type tipo de la version vigente, o null
     * @param limit limite y orden estable
     * @return versiones vigentes con su item cargado en la misma consulta
     */
    @Query("select v from ItemVersionEntity v join fetch v.item i "
            + "where i.organizationId = :organizationId and i.deletedAt is null and i.sourceItemId is null "
            + "and i.inBank = true and v.deletedAt is null "
            + "and v.versionNumber = (select max(latest.versionNumber) from ItemVersionEntity latest "
            + "where latest.item = i) "
            + "and (:authorId is null or i.authorId = :authorId) "
            + "and (:cohortId is null or i.courseCohortId = :cohortId) "
            + "and (:type is null or v.type = :type) "
            + "and (:categoryId is null or exists (select link from ItemCategoryLinkEntity link, ItemCategoryEntity cat "
            + "where link.itemId = i.id and link.categoryId = cat.id "
            + "and (cat.id = :categoryId or cat.parentId = :categoryId) "
            + "and link.deletedAt is null and cat.deletedAt is null)) order by i.id")
    List<ItemVersionEntity> findForExport(@Param("organizationId") UUID organizationId,
                                          @Param("authorId") String authorId, @Param("cohortId") UUID cohortId,
                                          @Param("categoryId") Long categoryId, @Param("type") ItemType type,
                                          Pageable limit);
}
