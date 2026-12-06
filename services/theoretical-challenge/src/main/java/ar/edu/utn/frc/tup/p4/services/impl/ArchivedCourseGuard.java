package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * CI-54 - Una pregunta de un curso archivado no se edita (HU51, CA3).
 *
 * <p>Vale para cualquier edicion, errata incluida: el curso cerro y sus notas quedaron. El estado sale
 * de la proyeccion de {@code courses.events} ({@code course_cohort_state}) cruzada con la cohorte que
 * cada contenido guardo al componerse. Un contenido sin cohorte no se puede ubicar y no bloquea; la
 * proyeccion es eventual (riesgo aceptado por la HU).</p>
 */
@Component
@RequiredArgsConstructor
public class ArchivedCourseGuard {

    /** La clave i18n del rechazo, con el campo que lo causa como lo lee {@code parseBackendError}. */
    public static final String REJECTION = "course_cohort_id: item.edit.course_archived";

    /** Para cruzar los contenidos de la pregunta con las cohortes archivadas. */
    private final ContentRepository contentRepository;

    /**
     * Rechaza la edicion si la pregunta esta en un contenido de un curso archivado.
     *
     * @param itemId la pregunta que se edita
     * @throws TheoryException 409 si algun contenido vivo que la usa es de una cohorte archivada
     */
    public void check(final Long itemId) {
        if (contentRepository.existsActiveContentUsingItemInArchivedCohort(itemId)) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_COURSE_ARCHIVED, REJECTION);
        }
    }
}
