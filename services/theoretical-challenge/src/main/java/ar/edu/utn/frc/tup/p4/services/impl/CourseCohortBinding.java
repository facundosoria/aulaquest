package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * CI-54 - Decide la cohorte de Cursos de un contenido al componerlo (HU51).
 *
 * <p>El contenido no conocia su curso, y sin eso no se puede rechazar la edicion de una pregunta de un
 * curso archivado. La cohorte la manda el front desde el contexto de la autoria, pero no se guarda tal
 * cual: Cursos (Tema 02) es la fuente de la pertenencia, asi que se pregunta por {@link G02Port} si el
 * profesor es docente con escritura de esa cohorte. Una cohorte archivada ya no esta activa y Cursos
 * responde que no pertenece: no se puede componer en un curso cerrado.</p>
 *
 * <p>El vinculo es inmutable: la recomposicion del mismo desafio conserva el del contenido anterior, y
 * pedir otro distinto es un conflicto. La pertenencia se vuelve a preguntar en cada composicion con cohorte,
 * tambien al recomponer. El contenido anterior cuenta aunque este dado de baja: el vinculo es del desafio, no
 * del contenido vivo, y darlo de baja no lo pasa a otro curso. Uno sin cohorte no
 * acepta una despues (409): asi nadie adopta un desafio ajeno metiendolo en su curso. El vinculo desafio-cohorte
 * autoritativo es del Motor (Tema 03) y
 * todavia no hay contrato para pedirlo; hasta entonces lo que se compone sin cohorte queda sin curso.</p>
 */
@Component
@RequiredArgsConstructor
public class CourseCohortBinding {

    /** El rechazo de una cohorte de la que el profesor no es docente con escritura. */
    static final String NOT_MEMBER = "course_cohort_id: content.course_cohort.not_member";

    /** El rechazo de una recomposicion que cambia la cohorte del desafio. */
    static final String MISMATCH = "course_cohort_id: content.course_cohort.mismatch";

    /**
     * Los roles de Cursos que componen en el curso: el mismo criterio que {@code CourseBankGuard.requireWriter} de
     * HU111 (revision del PR #112). El de solo lectura no carga nunca.
     */
    private static final Set<CohortRole> WRITERS = Set.of(CohortRole.PROFESSOR, CohortRole.GESTOR);

    /** Para leer la cohorte del contenido que se reemplaza. */
    private final ContentRepository contentRepository;

    /** Cursos, la fuente de la pertenencia (HU23). */
    private final G02Port courses;

    /**
     * La cohorte con la que se guarda el contenido nuevo.
     *
     * @param organizationId HU112: the caller's organization, sent to Courses with the membership query
     * @param teacherId   el profesor que compone, ya duenio del desafio
     * @param challengeId el desafio del motor
     * @param requested   la cohorte que mando el front, o {@code null}
     * @return la cohorte validada, la del contenido anterior del desafio, o {@code null} si no hay ninguna
     * @throws TheoryException 403 si el profesor no es docente con escritura de la cohorte (pedida o heredada del
     *                         contenido anterior); 409 si la recomposicion pide otra cohorte que la que ya tiene
     */
    public UUID resolve(final UUID organizationId, final String teacherId, final UUID challengeId, final UUID requested) {
        final Optional<ContentEntity> last = contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId);
        // El curso se fija al crear el contenido: uno sin curso no se puede asignar despues, o un profesor podria
        // adoptar un desafio ajeno metiendolo en su curso.
        final UUID cohort = last.isPresent() ? last.get().cohortIdForAccess() : requested;
        // F-01: chequeo de integridad de la fila (no compara contra la peticion, eso lo hace el 409 de abajo): si el
        // contenido anterior ya pertenece a una cohorte, su dueno tiene que ser esa misma cohorte.
        last.ifPresent(previous -> ContentOwnership.requireSameCohort(previous, previous.getCourseCohortId()));
        if (last.isPresent() && requested != null && !requested.equals(cohort)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH, MISMATCH);
        }
        // Tambien al recomponer: quien perdio la escritura, paso a solo lectura o tiene el curso archivado no
        // reemplaza el contenido del curso, aunque siga siendo duenio del desafio.
        if (cohort != null && !teaches(organizationId, teacherId, cohort)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER, NOT_MEMBER);
        }
        return cohort;
    }

    /**
     * Si el profesor es docente con escritura de la cohorte, segun Cursos.
     *
     * @param organizationId HU112: the caller's organization
     * @param teacherId el profesor, como lo identifica la plataforma
     * @param cohortId  la cohorte
     * @return {@code true} si es docente con escritura ({@link #WRITERS}, con lectura y escritura); un id que no es
     *         UUID no pertenece
     */
    private boolean teaches(final UUID organizationId, final String teacherId, final UUID cohortId) {
        final UUID userId;
        try {
            userId = UUID.fromString(teacherId);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return courses.membershipOf(organizationId, cohortId, userId)
                .filter(membership -> WRITERS.contains(membership.role()) && membership.canRead())
                .map(CohortMembership::canWrite)
                .orElse(false);
    }
}
