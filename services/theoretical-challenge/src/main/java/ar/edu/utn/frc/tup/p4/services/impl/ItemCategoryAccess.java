package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * BAN-07 - Quien ve y quien cambia una categoria del banco.
 *
 * <p>Toda categoria es de un curso: sirve para las preguntas de ese curso, la ve todo docente del curso y la cambia
 * cualquiera que escribe en el (Cursos lo decide en cada pedido, {@link CourseBankGuard}). Las personales anteriores a
 * BAN-07, sin curso, ya no sirven en ningun lado. Para quien no puede verla, responde el mismo 404 de una categoria
 * inexistente (HU11, D8).</p>
 */
@Component
@RequiredArgsConstructor
public class ItemCategoryAccess {

    /** Las categorias del banco. */
    private final ItemCategoryRepository categoryRepository;

    /** Quien es docente del curso, segun Cursos. */
    private final CourseBankGuard courseBankGuard;

    /**
     * La categoria del curso que el profesor puede cambiar: 403 si solo lee el curso, 404 si no es docente o si es
     * una personal anterior a BAN-07.
     *
     * @param organizationId HU112: the caller's organization
     * @param categoryId     la categoria
     * @param authorId       el profesor
     * @return la categoria viva
     */
    public ItemCategoryEntity writable(final UUID organizationId, final Long categoryId, final String authorId) {
        final ItemCategoryEntity category = categoryRepository
                .findByIdAndOrganizationIdAndDeletedAtIsNull(categoryId, organizationId)
                .orElseThrow(() -> notFound(categoryId, authorId));
        if (!category.isOfCourse()) {
            throw notFound(categoryId, authorId);
        }
        courseBankGuard.requireItemWriter(organizationId, category.getCourseCohortId(), authorId,
                () -> notFound(categoryId, authorId));
        return category;
    }

    /**
     * Falla con 404 si la categoria no es del curso que se lista.
     *
     * @param organizationId HU112: the caller's organization
     * @param categoryId     la categoria
     * @param authorId       el profesor
     * @param cohortId       el curso que se lista, ya validado, o {@code null}
     */
    public void requireVisible(final UUID organizationId, final Long categoryId, final String authorId,
                               final UUID cohortId) {
        categoryRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(categoryId, organizationId)
                .filter(category -> usable(category, cohortId))
                .orElseThrow(() -> notFound(categoryId, authorId));
    }

    /**
     * Falla con el mismo 404 de una pregunta ajena si alguna categoria no se puede usar (escenario 5).
     *
     * @param organizationId HU112: the caller's organization
     * @param wanted         las categorias pedidas, sin repetidos
     * @param cohortId       el curso de la pregunta
     * @param authorId       el profesor
     */
    public void requireAllUsable(final UUID organizationId, final Set<Long> wanted, final UUID cohortId,
                                 final String authorId) {
        if (wanted.isEmpty()) {
            return;
        }
        final Set<Long> usable = categoryRepository
                .findAllByIdInAndOrganizationIdAndDeletedAtIsNull(wanted, organizationId).stream()
                .filter(category -> usable(category, cohortId))
                .map(ItemCategoryEntity::getId).collect(Collectors.toSet());
        wanted.stream()
                .filter(categoryId -> !usable.contains(categoryId))
                .min(Comparator.naturalOrder())
                .ifPresent(missing -> {
                    throw notFound(missing, authorId);
                });
    }

    /**
     * HU18-D3: distingue la categoria ajena solo para la metrica; el 404 publico es el mismo.
     *
     * @param categoryId la categoria pedida
     * @param authorId   el profesor
     * @return el 404 de categoria inexistente
     */
    ResponseStatusException notFound(final Long categoryId, final String authorId) {
        final String message = "no existe la categoria " + categoryId;
        final boolean foreign = categoryRepository.findById(categoryId)
                .filter(category -> !authorId.equals(category.getAuthorId())).isPresent();
        return foreign
                ? new OwnershipDeniedException(HttpStatus.NOT_FOUND, message)
                : new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    /**
     * Una categoria sirve solo para las preguntas, o el listado, de su curso.
     *
     * @param category la categoria viva
     * @param cohortId el curso de la pregunta o del listado, o {@code null}
     * @return {@code true} si la puede usar
     */
    private static boolean usable(final ItemCategoryEntity category, final UUID cohortId) {
        return category.isOfCourse() && category.getCourseCohortId().equals(cohortId);
    }
}
