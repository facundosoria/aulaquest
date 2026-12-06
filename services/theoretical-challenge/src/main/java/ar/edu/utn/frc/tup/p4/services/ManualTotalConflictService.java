package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ResolveTotalGradeConflictRequest.Choice;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** O-6 / HU53: resuelve bajo el bloqueo comun una nota total manual en conflicto. */
@Service
@RequiredArgsConstructor
public class ManualTotalConflictService {

    /** Motivo auditable de la vuelta a la nota calculada. */
    private static final String CALCULATED_REASON = "El profesor eligio la nota calculada tras un ajuste total manual";

    /** Respuesta si Motor no conserva la nota del intento. */
    private static final String NO_ENGINE_GRADE = "el motor ya no tiene una nota vigente";

    /** Mensaje del 404 cuando el intento entregado no existe o se dio de baja. */
    private static final String ATTEMPT_NOT_FOUND = "no existe el intento entregado";

    /** Mensaje del 404 cuando el contenido del intento no existe o se dio de baja. */
    private static final String CONTENT_NOT_FOUND = "no existe el contenido";

    /** Intento entregado, para llegar a la evaluacion por su id de entrega. */
    private final EvaluationRepository evaluations;
    /** Autoria del contenido del intento. */
    private final ContentRepository contents;

    /** Quien puede asentar notas en el curso del contenido. */
    private final ContentAccessGuard access;
    /** Detalle que se actualiza junto con la decision. */
    private final EvaluationItemRepository details;
    /** Candidatos durables de HU53. */
    private final EvaluationRevisionRepository preparations;
    /** Pedido original y su identificador de operacion. */
    private final RecalculationRepository recalculations;
    /** Lectura del candidato persistido. */
    private final RecalculationScorer scorer;
    /** Cuenta unica de la nota. */
    private final GradeConsolidator consolidator;
    /** Unico punto de rectificacion academica. */
    private final GradeRevisionService revisions;
    /** Instante UTC de la decision. */
    private final Clock clock;
    /** HU116: levanta las anulaciones de integridad vigentes cuando el profesor elige la nota calculada. */
    private final IntegrityAnnulmentLiftService annulmentLifts;

    /**
     * Resuelve la ultima preparacion manual vigente sin alterar una nota ajena o desactualizada.
     * Sirve para cualquier intento, con o sin correccion manual.
     * @param organizationId HU112: caller organization
     * @param teacherId profesor del gateway
     * @param attemptId id de entrega del intento de un contenido propio
     * @param choice decision del profesor
     * @return nota y revision vigentes despues de la decision
     * @throws ResponseStatusException 404 si no existe el intento o su contenido, 409 si no hay conflicto vigente
     * @throws ResponseStatusException 403 si el docente del curso no puede corregir
     */
    @Transactional
    public AdjustedTotalGradeResponse resolve(final UUID organizationId, final String teacherId,
                                               final UUID attemptId, final Choice choice) {
        // Solo el id y el contenido: la entidad se carga por primera vez bajo el bloqueo.
        final EvaluationRepository.DeliveryRef delivered = evaluations
                .findRefByDeliveryIdAndOrganizationId(attemptId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, ATTEMPT_NOT_FOUND));
        final ContentEntity content = contents.findByIdAndOrganizationIdAndDeletedAtIsNull(
                        delivered.contentId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CONTENT_NOT_FOUND));
        access.requireCorrector(content, teacherId);
        final EvaluationEntity evaluation = evaluations.lockById(delivered.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));
        if (!evaluation.hasRecoverableGrade()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, NO_ENGINE_GRADE);
        }
        final List<EvaluationRevisionEntity> unfinished = preparations.findUnfinished(evaluation.getId());
        final EvaluationRevisionEntity conflict = unfinished.stream()
                .filter(work -> RevisionStatus.INCOMPATIBLE.equals(work.getStatus())
                        && RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT.equals(work.getIncompatibleItems()))
                .reduce((previous, current) -> current)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "no hay un ajuste total en conflicto"));
        if (!unfinished.getLast().getId().equals(conflict.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "hay un recalculo posterior pendiente");
        }
        final List<EvaluationItemEntity> items = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> !item.isDeleted()).toList();
        requireFresh(evaluation, conflict, items);
        final List<RecalculationScorer.Score> scores = scorer.read(conflict.getItemsSnapshot());
        final Map<Long, EvaluationItemEntity> byQuestion = items.stream()
                .collect(Collectors.toMap(EvaluationItemEntity::getContentItemId, Function.identity()));
        final var candidate = scores.stream().map(score -> new EvaluationItemEntity(evaluation.getId(),
                score.contentItemId(), score.assigned(), score.obtained())).toList();
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(candidate);
        requireCompatible(consolidation, scores, byQuestion);
        scores.forEach(score -> byQuestion.get(score.contentItemId())
                .applyRecalculatedScore(score.assigned(), score.obtained()));
        final RecalculationEntity job = recalculations.findById(conflict.getRecalculationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "el pedido de recalculo del conflicto ya no existe"));
        GradeRevisionService.GradeConfirmation confirmation = null;
        if (choice == Choice.USE_CALCULATED) {
            confirmation = revisions.confirm(evaluation, new GradeRevisionService.GradeChange(consolidation.total(),
                    RectificationOrigin.RECALCULATION, CALCULATED_REASON, teacherId, job.getOperationId()));
            if (confirmation.outcome() == GradeRevisionService.Outcome.NOT_FINAL) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, NO_ENGINE_GRADE);
            }
            // Con la misma nota no hay revision nueva: la eleccion queda en la revision vigente, y de ahi se sabe
            // que el profesor dejo de ser la autoridad de la nota (O-6).
            if (confirmation.outcome() == GradeRevisionService.Outcome.RECTIFIED) {
                annulmentLifts.liftByRectification(evaluation, confirmation.auditId(), teacherId);
            }
            conflict.setGradeRevision(confirmation.gradeRevision());
        }
        evaluation.setCriterionFingerprint(job.getCriterionFingerprint());
        conflict.setStatus(RevisionStatus.CONFIRMED);
        final Instant completedAt = clock.instant();
        conflict.setCompletedAt(completedAt);
        preparations.discardEarlierConflicts(evaluation.getId(), conflict.getRecalculationId(), completedAt);
        return new AdjustedTotalGradeResponse(evaluation.getGrade(), evaluation.getGradeRevision(),
                confirmation == null ? null : confirmation.auditId(),
                confirmation != null && confirmation.outcome() == GradeRevisionService.Outcome.RECTIFIED);
    }

    /**
     * El conflicto sigue siendo el de la nota vigente: ni la revision, ni el detalle, ni otro recalculo cambiaron.
     * @param evaluation la evaluacion bloqueada
     * @param conflict el conflicto a resolver
     * @param items el detalle vigente
     */
    private void requireFresh(final EvaluationEntity evaluation, final EvaluationRevisionEntity conflict,
                              final List<EvaluationItemEntity> items) {
        if (!Objects.equals(conflict.getBaseGradeRevision(), evaluation.getGradeRevision())
                || !Objects.equals(conflict.getBaseSnapshot(), scorer.snapshot(items))
                || preparations.hasNewerConfirmed(evaluation.getId(), conflict.getRecalculationId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el conflicto quedo desactualizado");
        }
    }

    /**
     * El candidato calculado cubre exactamente las preguntas vigentes y es compatible.
     * @param consolidation la nota del candidato
     * @param scores los puntajes calculados
     * @param byQuestion las preguntas vigentes
     */
    private static void requireCompatible(final GradeConsolidator.Consolidation consolidation,
                                          final List<RecalculationScorer.Score> scores,
                                          final Map<Long, EvaluationItemEntity> byQuestion) {
        if (!consolidation.isCompatible() || !consolidation.isComplete()
                || scores.size() != byQuestion.size()
                || scores.stream().anyMatch(score -> !byQuestion.containsKey(score.contentItemId()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el candidato ya no es compatible");
        }
    }
}
