package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * CI-73 - Un contenido publicado como {@code IMMEDIATE} nunca pasa a {@code DEFERRED} (HU48, CA3).
 *
 * <p>El modo de correccion se calcula al componer y el motor ya le prometio al alumno el
 * resultado en segundos. Si una edicion convierte una de sus preguntas en una que corrige un
 * profesor (o una IA), esa promesa se rompe: la edicion se rechaza con 409 y hace falta una
 * pregunta nueva en un contenido nuevo.</p>
 */
@Component
@RequiredArgsConstructor
public class ImmediateContentGuard {

    /** La clave i18n del rechazo, con el campo que lo causa como lo lee {@code parseBackendError}. */
    public static final String REJECTION = "type: item.edit.teacher_review_in_immediate_content";

    /** Para saber si la pregunta esta en algun contenido inmediato. */
    private final ContentRepository contentRepository;

    /**
     * Rechaza la edicion si haria esperar correccion humana a un contenido inmediato.
     *
     * @param itemId  la pregunta que se edita
     * @param newType el tipo de la version nueva
     * @throws TheoryException 409 si la pregunta esta en un contenido {@code IMMEDIATE}
     *                                 y el tipo nuevo necesita a un profesor
     */
    public void check(final Long itemId, final ItemType newType) {
        if (newType.needsTeacherReview()
                && contentRepository.existsActiveContentUsingItem(itemId, CorrectionMode.IMMEDIATE)) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_TEACHER_REVIEW_IN_IMMEDIATE_CONTENT, REJECTION);
        }
    }
}
