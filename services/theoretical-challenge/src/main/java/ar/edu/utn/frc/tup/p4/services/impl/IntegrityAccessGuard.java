package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** HU115, D8: oculta evaluaciones ajenas al profesor autenticado. */
@Service
@RequiredArgsConstructor
public class IntegrityAccessGuard {
    /** Mensaje común para una evaluación inexistente o ajena. */
    private static final String NOT_FOUND = "no existe la evaluación";
    /** Repositorio que limita evaluaciones al autor del contenido. */
    private final EvaluationRepository evaluations;

    /** Autorizacion del curso del cuestionario. */
    private final ContentAccessGuard access;

    /**
     * Devuelve la evaluación de la organización si quien llama lee el curso del contenido o tiene el permiso de
     * auditoría de organización; si no, 404 (D8).
     *
     * @param organizationId organization that owns the evaluation
     * @param evaluationId evaluación solicitada
     * @param actorId identidad del profesor o administrador
     * @param organizationAuditor whether the caller has the organization audit permission
     * @return evaluación visible al actor
     */
    public EvaluationEntity requireReviewable(final UUID organizationId, final UUID evaluationId,
                                               final String actorId, final boolean organizationAuditor) {
        final EvaluationEntity evaluation = evaluations.findByIdAndOrganizationId(evaluationId, organizationId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
        if (!organizationAuditor) {
            access.requireReader(access.content(evaluation.getContentId()), actorId);
        }
        return evaluation;
    }

    /**
     * Sin curso no hay nada que validar: la lista cae en lo propio sin curso.
     * @param organizationId organizacion de quien consulta
     * @param cohortId curso pedido, o null
     * @param actorId identidad
     */
    public void requireCourseReader(final UUID organizationId, final UUID cohortId, final String actorId) {
        access.requireCourseReader(organizationId, cohortId, actorId);
    }

    /**
     * Como {@link #requireCorrector}, sin cargar la evaluacion: quien la bloquea despues la lee fresca.
     * @param organizationId organizacion de quien actua; otra distinta a la del contenido es un 404
     * @param evaluationId entrega
     * @param actorId identidad
     */
    public void authorizeCorrector(final UUID organizationId, final UUID evaluationId, final String actorId) {
        final UUID contentId = evaluations.findActiveContentId(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
        final ContentEntity content = access.content(contentId);
        if (!organizationId.equals(content.getOrganizationId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        access.requireCorrector(content, actorId);
    }

    /**
     * Solo un profesor del curso con escritura puede actuar sobre una alerta.
     * @param organizationId organizacion de la entrega
     * @param evaluationId entrega
     * @param actorId identidad
     * @return entrega autorizada
     */
    public EvaluationEntity requireCorrector(final UUID organizationId, final UUID evaluationId,
                                             final String actorId) {
        final EvaluationEntity evaluation = evaluations.findByIdAndOrganizationId(evaluationId, organizationId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
        access.requireCorrector(access.content(evaluation.getContentId()), actorId);
        return evaluation;
    }
}
