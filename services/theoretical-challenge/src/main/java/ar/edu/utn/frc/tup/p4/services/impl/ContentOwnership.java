package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ContentOwnerType;

import java.util.UUID;

/**
 * F-01: la invariante entre la propiedad de un contenido y la cohorte del desafio que sirve.
 *
 * <p>Si un contenido pertenece a una cohorte, esa cohorte tiene que ser la misma que la del desafio servido
 * ({@code owner_id = challenge.course_cohort_id}). Un contenido con {@code owner_id} de otra cohorte
 * mezclaria dos cursos y sus docentes verian un cuestionario que no les corresponde: se rechaza, no se corrige
 * en silencio.</p>
 */
public final class ContentOwnership {

    /** La invariante rota: el dueno y la cohorte del desafio no coinciden. */
    static final String COHORT_MISMATCH = "owner_id: content.owner.cohort_mismatch";

    private ContentOwnership() {
    }

    /**
     * Exige que la propiedad del contenido y la cohorte del desafio sean la misma cuando las dos existen.
     *
     * @param content           el contenido, de una version anterior o de la que se esta por escribir
     * @param challengeCohortId la cohorte del desafio servido, o {@code null} si no tiene
     * @throws TheoryException 409 si el contenido es de una cohorte y el desafio de otra
     */
    public static void requireSameCohort(final ContentEntity content, final UUID challengeCohortId) {
        requireSameCohort(content.getOwnerType(), content.getOwnerId(), challengeCohortId);
    }

    /**
     * Exige que el dueno y la cohorte del desafio sean la misma cuando el dueno es una cohorte.
     *
     * @param ownerType         el tipo de dueno, o {@code null} en una fila legacy
     * @param ownerId           el dueno, o {@code null} si no se pudo guardar
     * @param challengeCohortId la cohorte del desafio servido, o {@code null} si no tiene
     * @throws TheoryException 409 si el dueno es una cohorte y no es la del desafio
     */
    public static void requireSameCohort(final ContentOwnerType ownerType, final UUID ownerId,
                                         final UUID challengeCohortId) {
        if (ownerType == ContentOwnerType.COHORT && ownerId != null && challengeCohortId != null
                && !ownerId.equals(challengeCohortId)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH, COHORT_MISMATCH);
        }
    }
}
