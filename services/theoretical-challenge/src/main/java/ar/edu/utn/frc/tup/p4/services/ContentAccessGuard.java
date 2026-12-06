package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Autorizacion por curso; las copias del marketplace sin curso conservan su autor. */
@Component
@RequiredArgsConstructor
public class ContentAccessGuard {

    /** Pertenencia autoritativa de Cursos. */
    private final CourseBankGuard courses;

    /** Contenidos de las entregas y versiones historicas. */
    private final ContentRepository contents;

    /** Vinculo entre la entrega y su version del cuestionario. */
    private final EvaluationRepository evaluations;

    /**
     * Autoriza una cola acotada al curso, con lectura administrativa.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso opcional; null reserva el fallback propio sin curso
     * @param userId lector
     */
    public void requireCourseReader(final UUID organizationId, final UUID cohortId, final String userId) {
        if (cohortId != null && !isAdmin()) {
            courses.requireReader(organizationId, cohortId, userId);
        }
    }

    /**
     * Obtiene el cuestionario de una entrega viva.
     * @param evaluationId entrega
     * @return version del cuestionario
     */
    public ContentEntity forEvaluation(final UUID evaluationId) {
        return content(evaluations.findActiveContentId(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion")));
    }

    /**
     * Lee una version, incluso reemplazada.
     * @param contentId version
     * @return contenido existente
     */
    public ContentEntity content(final UUID contentId) {
        return contents.findById(contentId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
    }

    /**
     * Autoriza la lectura sin revelar datos de otros cursos.
     * @param content contenido
     * @param userId lector
     */
    public void requireReader(final ContentEntity content, final String userId) {
        if (isAdmin()) {
            return;
        }
        // F-01: la cohorte nueva manda; las filas legacy sin owner siguen usando course_cohort_id.
        final UUID cohort = content.cohortIdForAccess();
        if (cohort == null) {
            requireAuthor(content, userId);
        } else {
            courses.requireContentReader(content.getOrganizationId(), cohort, userId);
        }
    }

    /**
     * Autoriza editar el cuestionario sin revelar que existe a quien no es del curso (HU11).
     *
     * @param content contenido
     * @param userId escritor
     */
    public void requireWriter(final ContentEntity content, final String userId) {
        requireNotAdmin();
        final UUID cohort = content.cohortIdForAccess();
        if (cohort == null) {
            requireAuthor(content, userId);
        } else {
            courses.requireContentWriter(content.getOrganizationId(), cohort, userId);
        }
    }

    /**
     * F-02: autoriza editar el contenido del desafio desde sus rutas propias: preguntas, puntajes y restauracion.
     *
     * <p>En un contenido de cohorte escribe el docente asignado con escritura, sea o no el autor. Igual que
     * {@link #requireWriter}: quien no es docente de la cohorte recibe 404 y no se entera de que el contenido existe
     * (HU11); para editar contenido de otra cohorte se lo copia a la propia. ADMIN es de solo lectura.</p>
     *
     * @param content contenido
     * @param userId  escritor
     */
    public void requireContentEditor(final ContentEntity content, final String userId) {
        requireWriter(content, userId);
    }

    /**
     * Autoriza editar cada cuestionario de la lista.
     * @param contentIds cuestionarios que usan una pregunta
     * @param userId escritor
     * @return los desafios de esos cuestionarios
     */
    public Set<UUID> challengesWrittenBy(final Collection<UUID> contentIds, final String userId) {
        final Set<UUID> challenges = new LinkedHashSet<>();
        for (final UUID contentId : contentIds) {
            final ContentEntity content = content(contentId);
            // El banco no revela que la pregunta existe: el no miembro sigue recibiendo 404 (HU11).
            requireWriter(content, userId);
            challenges.add(content.getChallengeId());
        }
        return challenges;
    }

    /**
     * Autoriza asentar notas, sin habilitar al gestor ni al administrador.
     * @param content contenido de la entrega
     * @param userId corrector
     */
    public void requireCorrector(final ContentEntity content, final String userId) {
        requireNotAdmin();
        final UUID cohort = content.cohortIdForAccess();
        if (cohort == null) {
            requireAuthor(content, userId);
        } else {
            courses.requireContentCorrector(content.getOrganizationId(), cohort, userId);
        }
    }

    /**
     * Reconoce el rol de plataforma solo desde la autenticacion del gateway.
     * @return si la identidad actual es administradora
     */
    public static boolean isAdmin() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    /** El administrador lee todo el cuestionario, asi que no se lo oculta: puede verlo, pero no editarlo ni corregirlo. */
    private static void requireNotAdmin() {
        if (isAdmin()) {
            throw new OwnershipDeniedException("el administrador solo lee el contenido");
        }
    }

    private static void requireAuthor(final ContentEntity content, final String userId) {
        if (!userId.equals(content.getAuthorId())) {
            // Sin curso no hay a quien mostrarselo: quien no es el autor no se entera de que existe.
            throw new OwnershipDeniedException(HttpStatus.NOT_FOUND, "no existe el contenido");
        }
    }
}
