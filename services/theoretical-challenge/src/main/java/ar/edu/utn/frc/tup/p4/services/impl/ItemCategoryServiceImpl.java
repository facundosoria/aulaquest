package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategorySummary;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryLinkEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryTag;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryLinkRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU110 - Categorias del banco de preguntas.
 *
 * <p>BAN-07: toda categoria es de un curso, como su banco (HU111). La ve todo docente del curso y la crea,
 * renombra, borra o asigna quien escribe en el, sin importar quien la creo; Cursos decide en cada pedido
 * ({@link CourseBankGuard}). Las personales anteriores, sin curso, ya no se listan ni se usan.</p>
 *
 * <p>Cambiar las categorias de una pregunta no crea una version ni toca sus contenidos: la
 * categoria es de la pregunta, no de lo que ve el alumno. Por eso tampoco deja fila en
 * {@code item_audit}, que registra los cambios del contenido de la pregunta (HU34).</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ItemCategoryServiceImpl implements ItemCategoryService {

    /** Cuantas categorias de primer nivel vivas puede tener un curso, entre todos sus docentes. */
    public static final int MAX_CATEGORIES_PER_COURSE = 100;

    /** BAN-07: cuantas subcategorias vivas puede tener una categoria. */
    public static final int MAX_SUBCATEGORIES_PER_CATEGORY = 20;

    /** En cuantas categorias puede estar una pregunta. */
    public static final int MAX_CATEGORIES_PER_ITEM = 20;

    /** Los datos variables del rechazo por limite. */
    private static final String MAX = "max";

    /** BAN-07: el indice unico de nombre entre las categorias de primer nivel de un curso. */
    static final String COURSE_NAME_INDEX = "ux_item_categories_course_name";

    /** BAN-07: el indice unico de nombre entre las subcategorias de una categoria. */
    static final String PARENT_NAME_INDEX = "ux_item_categories_parent_name";

    /** Las categorias del banco. */
    private final ItemCategoryRepository categoryRepository;

    /** Las asociaciones entre preguntas y categorias. */
    private final ItemCategoryLinkRepository linkRepository;

    /** Para leer la pregunta del banco. */
    private final ItemRepository itemRepository;

    /** El reloj UTC de la aplicacion. */
    private final Clock clock;

    /** BAN-07: quien es docente del curso, segun Cursos. */
    private final CourseBankGuard courseBankGuard;

    /** BAN-07: quien puede cambiar una pregunta del banco. */
    private final BankItemAccess bankAccess;

    /** BAN-07: quien ve y quien cambia una categoria. */
    private final ItemCategoryAccess categoryAccess;

    /**
     * Las categorias vivas del curso, de todos sus docentes, con su cantidad de preguntas.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId el profesor
     * @param cohortId BAN-07: el curso
     * @return las categorias por nombre
     */
    @Override
    @Transactional(readOnly = true)
    public List<ItemCategoryResponse> list(final UUID organizationId, final String authorId, final UUID cohortId) {
        courseBankGuard.requireReader(organizationId, cohortId, authorId);
        return categoryRepository.listCourseWithItemCount(organizationId, cohortId);
    }

    /**
     * Crea una categoria del curso, o una subcategoria si viene el padre, si no se paso el limite y el nombre
     * esta libre entre sus hermanas.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param name     el nombre ya recortado
     * @param authorId el profesor
     * @param cohortId BAN-07: el curso
     * @param parentId BAN-07: la categoria padre, del mismo curso y de primer nivel, o {@code null}
     * @return la categoria nueva, sin preguntas
     */
    @Override
    public ItemCategoryResponse create(final UUID organizationId, final String name, final String authorId,
                                       final UUID cohortId, final Long parentId) {
        courseBankGuard.requireWriter(organizationId, cohortId, authorId);
        // shortcut: contar y despues insertar sin lock; dos altas a la vez con 99 (o 19) dejan una de mas. No
        // hay una fila que bloquear; si el limite pasa a ser estricto, un advisory lock por curso o por padre.
        if (parentId == null) {
            requireBelow(categoryRepository.countByOrganizationIdAndCourseCohortIdAndParentIdIsNullAndDeletedAtIsNull(
                    organizationId, cohortId), MAX_CATEGORIES_PER_COURSE, "name: item.category.limit_reached");
        } else {
            final ItemCategoryEntity parent = categoryRepository
                    .findByIdAndOrganizationIdAndDeletedAtIsNull(parentId, organizationId)
                    .filter(found -> cohortId.equals(found.getCourseCohortId()))
                    .orElseThrow(() -> categoryAccess.notFound(parentId, authorId));
            if (parent.getParentId() != null) {
                throw new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_TOO_DEEP,
                        "parent_id: item.category.too_deep", Map.of());
            }
            requireBelow(categoryRepository.countByParentIdAndDeletedAtIsNull(parentId),
                    MAX_SUBCATEGORIES_PER_CATEGORY, "name: item.category.subcategory_limit_reached");
        }
        if (categoryRepository.nameTakenInCourse(organizationId, cohortId, parentId, name)) {
            throw nameTaken(null);
        }
        final ItemCategoryEntity category = new ItemCategoryEntity(organizationId, cohortId, authorId, name,
                clock.instant());
        category.setParentId(parentId);
        final ItemCategoryEntity saved = saveCategory(category);
        return new ItemCategoryResponse(saved.getId(), saved.getName(), 0L, parentId);
    }

    private static void requireBelow(final long live, final int max, final String message) {
        if (live >= max) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED, message, Map.of(MAX, max));
        }
    }

    /**
     * Renombra una categoria; chocar consigo misma con otras mayusculas no es repetir.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param name       el nombre nuevo ya recortado
     * @param authorId   el profesor
     * @return la categoria renombrada con su cantidad de preguntas
     */
    @Override
    public ItemCategoryResponse rename(final UUID organizationId, final Long categoryId, final String name,
                                       final String authorId) {
        final ItemCategoryEntity category = categoryAccess.writable(organizationId, categoryId, authorId);
        if (categoryRepository.nameTakenInCourseByOther(organizationId, category.getCourseCohortId(),
                category.getParentId(), name, categoryId)) {
            throw nameTaken(null);
        }
        category.setName(name);
        saveCategory(category);
        return new ItemCategoryResponse(categoryId, category.getName(), categoryRepository.countLiveItems(categoryId),
                category.getParentId());
    }

    /**
     * Da de baja la categoria y sus asociaciones vivas en la misma transaccion (CA5). BAN-07: con ella se dan de
     * baja sus subcategorias y las asociaciones de estas.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param authorId   el profesor
     */
    @Override
    public void delete(final UUID organizationId, final Long categoryId, final String authorId) {
        final ItemCategoryEntity category = categoryAccess.writable(organizationId, categoryId, authorId);
        final Instant now = clock.instant();
        category.markDeleted(now);
        categoryRepository.save(category);
        linkRepository.markDeletedByCategory(categoryId, now);
        categoryRepository.markChildrenDeleted(categoryId, now);
    }

    /**
     * Reemplaza las categorias de una pregunta del banco; una copia de contenido da 404.
     *
     * <p>BAN-07: una pregunta del curso la categoriza cualquier docente que escribe en el, no solo su autor.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta
     * @param categoryIds el conjunto completo
     * @param authorId    el profesor
     * @return las categorias que quedaron, por nombre
     */
    @Override
    public List<ItemCategorySummary> assign(final UUID organizationId, final Long itemId, final List<Long> categoryIds,
                                            final String authorId) {
        final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .filter(found -> !found.isCopy())
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        bankAccess.requireWritable(item, authorId);
        // Dos cambios a la vez sobre la misma pregunta (doble click en Guardar) leerian las mismas
        // asociaciones e insertarian dos veces el mismo par. Con la pregunta bloqueada, el segundo espera
        // y ve lo que dejo el primero; tambien deja firme el limite de 20.
        itemRepository.lockForEdit(itemId);
        replace(organizationId, itemId, item.getCourseCohortId(), categoryIds, authorId);
        return categoriesOf(List.of(itemId)).getOrDefault(itemId, List.of());
    }

    /**
     * Pone las categorias de una pregunta recien creada en la misma transaccion del alta.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta nueva
     * @param categoryIds las categorias elegidas
     * @param authorId    el profesor
     * @param cohortId    BAN-07: el curso de la pregunta
     */
    @Override
    public void assignToNewItem(final UUID organizationId, final Long itemId, final List<Long> categoryIds,
                                final String authorId, final UUID cohortId) {
        replace(organizationId, itemId, cohortId, categoryIds, authorId);
    }

    /**
     * Falla con 404 si la categoria no es del curso que se lista.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param categoryId la categoria
     * @param authorId   el profesor
     * @param cohortId   el curso que se lista, ya validado, o {@code null}
     */
    @Override
    @Transactional(readOnly = true)
    public void requireVisible(final UUID organizationId, final Long categoryId, final String authorId,
                               final UUID cohortId) {
        categoryAccess.requireVisible(organizationId, categoryId, authorId, cohortId);
    }

    /**
     * Las categorias vivas de varias preguntas en una sola consulta; sin preguntas no consulta.
     *
     * @param itemIds las preguntas; de cada una salen las categorias de su curso
     * @return las categorias de cada pregunta por nombre
     */
    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<ItemCategorySummary>> categoriesOf(final Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return linkRepository.findTagsOf(itemIds).stream()
                .collect(Collectors.groupingBy(ItemCategoryTag::itemId, LinkedHashMap::new,
                        Collectors.mapping(tag -> new ItemCategorySummary(tag.categoryId(), tag.name()),
                                Collectors.toList())));
    }

    /**
     * Deja la pregunta exactamente en las categorias pedidas: reactiva las que se habian quitado, quita
     * las que sobran y agrega las nuevas. Antes de tocar nada valida el limite y que todas se puedan usar.
     *
     * <p>BAN-07: como toda categoria es del curso y la ven todos sus docentes, la pregunta queda con el conjunto
     * pedido y nada mas, y el limite de 20 vale para el resultado. Una asociacion personal anterior a BAN-07 que
     * no se pidio tambien se quita: ya no se veia en ningun lado.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta, ya validada
     * @param cohortId    el curso de la pregunta
     * @param categoryIds el conjunto pedido, con repetidos posibles
     * @param authorId    el profesor
     */
    private void replace(final UUID organizationId, final Long itemId, final UUID cohortId,
                         final List<Long> categoryIds, final String authorId) {
        final Set<Long> wanted = new LinkedHashSet<>(categoryIds);
        if (wanted.size() > MAX_CATEGORIES_PER_ITEM) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED,
                    "category_ids: item.category.too_many", Map.of(MAX, MAX_CATEGORIES_PER_ITEM));
        }
        categoryAccess.requireAllUsable(organizationId, wanted, cohortId, authorId);

        final Instant now = clock.instant();
        final Map<Long, ItemCategoryLinkEntity> existing = linkRepository.findAllByItemId(itemId).stream()
                .collect(Collectors.toMap(ItemCategoryLinkEntity::getCategoryId, Function.identity()));
        final List<ItemCategoryLinkEntity> changed = new ArrayList<>();
        existing.forEach((categoryId, link) -> {
            if (wanted.contains(categoryId) && link.isDeleted()) {
                link.restore();
                changed.add(link);
            } else if (!wanted.contains(categoryId) && !link.isDeleted()) {
                link.markDeleted(now);
                changed.add(link);
            }
        });
        wanted.stream()
                .filter(categoryId -> !existing.containsKey(categoryId))
                .forEach(categoryId -> changed.add(new ItemCategoryLinkEntity(itemId, categoryId, now)));
        linkRepository.saveAll(changed);
    }

    /**
     * Guarda en el momento, para que un indice unico de nombre (dos altas a la vez) salga como el 409 de
     * nombre repetido y no como el 409 generico al commitear. El flush no es opcional: es lo que cubre
     * la carrera entre la comprobacion del nombre y el insert.
     *
     * <p>Solo esas restricciones son "nombre repetido". Cualquier otra se relanza tal cual, para no
     * esconder el error real detras de un mensaje equivocado.</p>
     *
     * @param category la categoria a guardar
     * @return la categoria guardada
     */
    private ItemCategoryEntity saveCategory(final ItemCategoryEntity category) {
        try {
            return categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            if (violates(ex, COURSE_NAME_INDEX) || violates(ex, PARENT_NAME_INDEX)) {
                throw nameTaken(ex);
            }
            throw ex;
        }
    }

    /**
     * Si la violacion viene de la restriccion con ese nombre, buscandola en toda la cadena de causas.
     *
     * @param ex         la violacion que tradujo Spring
     * @param constraint el nombre de la restriccion en la base
     * @return {@code true} si es esa restriccion
     */
    static boolean violates(final DataIntegrityViolationException ex, final String constraint) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && constraint.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    private static TheoryException nameTaken(final Throwable cause) {
        return new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_NAME_TAKEN, "name: item.category.name_taken",
                Map.of(), cause);
    }

    private ResponseStatusException itemNotFound(final Long itemId, final String authorId) {
        final String message = "no existe la pregunta " + itemId;
        final boolean foreign = itemRepository.findById(itemId)
                .filter(item -> !authorId.equals(item.getAuthorId())).isPresent();
        return foreign
                ? new OwnershipDeniedException(HttpStatus.NOT_FOUND, message)
                : new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
