package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * HU110 - Las categorias del banco. BAN-07: toda categoria es de un curso y la comparten sus docentes; las
 * personales anteriores, sin curso, quedan en la tabla pero ya no se leen.
 */
@Repository
public interface ItemCategoryRepository extends NoDeleteRepository<ItemCategoryEntity, Long> {

    /** El parametro de la organizacion en las consultas. */
    String ORGANIZATION = "organizationId";

    /** El parametro del nombre en las consultas. */
    String NAME = "name";

    /** BAN-07: el parametro de la categoria padre en las consultas. */
    String PARENT = "parentId";

    /**
     * Cuantas preguntas vivas del banco tiene la categoria {@code c}. BAN-07: cuentan tambien las de sus
     * subcategorias vivas, cada pregunta una sola vez.
     */
    String LIVE_ITEMS = "select count(distinct i.id) from ItemCategoryLinkEntity l, ItemCategoryEntity lc, "
            + "ItemEntity i where lc.id = l.categoryId and (lc.id = c.id or lc.parentId = c.id) "
            + "and lc.deletedAt is null and l.deletedAt is null "
            + "and i.id = l.itemId and i.deletedAt is null and i.sourceItemId is null and i.inBank = true";

    /**
     * BAN-07: si hay una hermana viva con ese nombre: otra de primer nivel del curso, u otra subcategoria del
     * mismo padre. Compara con {@code lower()} igual que {@code ux_item_categories_course_name} y
     * {@code ux_item_categories_parent_name}; el {@code IgnoreCase} de Spring Data usa {@code upper()}, que con
     * letras como "ß" no coincide con el indice.
     */
    String SAME_LIVE_SIBLING_NAME = "select case when count(c) > 0 then true else false end "
            + "from ItemCategoryEntity c where c.organizationId = :organizationId and c.courseCohortId = :cohortId "
            + "and ((:parentId is null and c.parentId is null) or c.parentId = :parentId) "
            + "and lower(c.name) = lower(:name) and c.deletedAt is null";

    /** La fila del listado, con su conteo como subconsulta: una sola consulta para toda la lista. */
    String LISTED = "select new ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse(c.id, c.name, (" + LIVE_ITEMS
            + "), c.parentId) from ItemCategoryEntity c where c.organizationId = :organizationId "
            + "and c.deletedAt is null ";

    /**
     * BAN-07: las categorias y subcategorias vivas del curso, de todos sus docentes, por nombre y con su conteo.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param cohortId el curso
     * @return sus categorias ordenadas por nombre sin distinguir mayusculas
     */
    @Query(LISTED + "and c.courseCohortId = :cohortId order by lower(c.name), c.id")
    List<ItemCategoryResponse> listCourseWithItemCount(@Param(ORGANIZATION) UUID organizationId,
                                                       @Param("cohortId") UUID cohortId);

    /**
     * BAN-07: una categoria viva de la organizacion, de curso o personal; quien la usa lo decide el servicio.
     *
     * @param id             la categoria
     * @param organizationId HU112: the caller's organization
     * @return la categoria, o vacio si no existe, es de otra organizacion o esta borrada
     */
    Optional<ItemCategoryEntity> findByIdAndOrganizationIdAndDeletedAtIsNull(Long id, UUID organizationId);

    /**
     * BAN-07: las categorias vivas de la organizacion entre las pedidas.
     *
     * @param ids            las categorias pedidas
     * @param organizationId HU112: the caller's organization
     * @return las que existen y estan vivas
     */
    List<ItemCategoryEntity> findAllByIdInAndOrganizationIdAndDeletedAtIsNull(Collection<Long> ids,
                                                                             UUID organizationId);

    /**
     * Las categorias y subcategorias vivas de un curso, para ubicar por nombre las preguntas de un archivo.
     *
     * @param organizationId HU112: the caller's organization
     * @param courseCohortId el curso
     * @return las categorias del curso, de los dos niveles
     */
    List<ItemCategoryEntity> findAllByOrganizationIdAndCourseCohortIdAndDeletedAtIsNull(UUID organizationId,
                                                                                       UUID courseCohortId);

    /**
     * BAN-07: si una hermana viva ya tiene ese nombre.
     *
     * @param organizationId HU112: the caller's organization
     * @param cohortId       el curso
     * @param parentId       la categoria padre, o {@code null} entre las de primer nivel
     * @param name           el nombre recortado
     * @return {@code true} si el nombre esta tomado
     */
    @Query(SAME_LIVE_SIBLING_NAME)
    boolean nameTakenInCourse(@Param(ORGANIZATION) UUID organizationId, @Param("cohortId") UUID cohortId,
                              @Param(PARENT) Long parentId, @Param(NAME) String name);

    /**
     * BAN-07: si otra hermana viva ya tiene ese nombre, para renombrar sin chocar consigo misma.
     *
     * @param organizationId HU112: the caller's organization
     * @param cohortId       el curso
     * @param parentId       la categoria padre, o {@code null} entre las de primer nivel
     * @param name           el nombre recortado
     * @param id             la categoria que se renombra
     * @return {@code true} si el nombre esta tomado por otra
     */
    @Query(SAME_LIVE_SIBLING_NAME + " and c.id <> :id")
    boolean nameTakenInCourseByOther(@Param(ORGANIZATION) UUID organizationId, @Param("cohortId") UUID cohortId,
                                     @Param(PARENT) Long parentId, @Param(NAME) String name,
                                     @Param("id") Long id);

    /**
     * BAN-07: cuantas categorias de primer nivel vivas tiene el curso, para el limite de 100.
     *
     * @param organizationId HU112: the caller's organization
     * @param cohortId       el curso
     * @return la cantidad
     */
    long countByOrganizationIdAndCourseCohortIdAndParentIdIsNullAndDeletedAtIsNull(UUID organizationId,
                                                                                   UUID cohortId);

    /**
     * BAN-07: cuantas subcategorias vivas tiene una categoria, para el limite de 20.
     *
     * @param parentId la categoria padre
     * @return la cantidad
     */
    long countByParentIdAndDeletedAtIsNull(Long parentId);

    /**
     * BAN-07: da de baja las subcategorias vivas de una categoria que se borra.
     *
     * @param parentId  la categoria borrada
     * @param deletedAt el instante de la baja
     * @return cuantas subcategorias se dieron de baja
     */
    @Modifying
    @Query("update ItemCategoryEntity c set c.deletedAt = :deletedAt where c.parentId = :parentId "
            + "and c.deletedAt is null")
    int markChildrenDeleted(@Param(PARENT) Long parentId, @Param("deletedAt") Instant deletedAt);

    /**
     * Cuantas preguntas vivas del banco tiene una categoria, para responder un renombre sin releer la lista.
     *
     * @param categoryId la categoria
     * @return la cantidad
     */
    @Query("select (" + LIVE_ITEMS + ") from ItemCategoryEntity c where c.id = :categoryId")
    long countLiveItems(@Param("categoryId") Long categoryId);
}
