package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** HU53, CI-70/CI-71: una transaccion corta por evaluacion; comparte el lock con HU34/HU54/HU96. */
@Service
@RequiredArgsConstructor
public class RecalculationProcessor {

    /** Evaluaciones y bloqueo comun con el docente. */
    private final EvaluationRepository evaluations;
    /** Detalle academico vigente. */
    private final EvaluationItemRepository details;
    /** Cola y preparaciones historicas. */
    private final EvaluationRevisionRepository preparations;
    /** Definiciones congeladas. */
    private final RecalculationRepository recalculations;
    /** Correctores sin mutaciones. */
    private final RecalculationScorer scorer;
    /** Unica consolidacion de HU54. */
    private final GradeConsolidator consolidator;
    /** Unico punto de confirmacion academica. */
    private final GradeRevisionService revisions;
    /** Refresca la candidata despues de esperar el bloqueo. */
    private final EntityManager entityManager;
    /** Fechas UTC. */
    private final Clock clock;

    /** CUE-02: leer el desafio sin precargar la evaluacion que luego se bloquea. */
    private final ContentRepository contents;

    /** Comparte el orden de locks desafio/evaluacion con la edicion. */
    private final ChallengeLifecycleService lifecycle;

    /**
     * Prepara o confirma una sola candidata; invocada por el worker fuera de otra transaccion.
     * @param preparationId trabajo durable
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(final UUID preparationId) {
        final EvaluationRevisionEntity preparation = preparations.findById(preparationId).orElse(null);
        if (preparation == null) {
            return;
        }
        evaluations.findActiveContentId(preparation.getEvaluationId()).flatMap(contents::findChallengeIdById)
                .ifPresent(lifecycle::requireActiveForOpening);
        final EvaluationEntity evaluation = evaluations.lockById(preparation.getEvaluationId()).orElse(null);
        entityManager.refresh(preparation);
        if (!processable(preparation) || preparations.hasEarlier(preparation.getEvaluationId(), preparation.getRecalculationId())) {
            return;
        }
        if (evaluation == null || !RecalculationRecorder.eligible(evaluation)
                || preparations.hasNewerConfirmed(preparation.getEvaluationId(), preparation.getRecalculationId())) {
            finish(preparation, RevisionStatus.DISCARDED);
            return;
        }
        final List<EvaluationItemEntity> items = activeDetails(evaluation);
        final RecalculationEntity job = recalculations.findById(preparation.getRecalculationId()).orElseThrow();
        if (RevisionStatus.PENDING.equals(preparation.getStatus())) {
            prepare(preparation, job, evaluation, items);
        } else if (!sameBase(preparation, evaluation, items)) {
            discardAndReplace(preparation);
        } else {
            apply(preparation, job, evaluation, items);
        }
    }

    /**
     * B6: resuelve en orden los trabajos pendientes antes de asentar o modificar un puntaje manual.
     * El llamador ya bloqueo la evaluacion; no bloquea pedidos ni abre otra transaccion.
     * @param evaluation evaluacion bloqueada, pendiente o con nota vigente
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void synchronize(final EvaluationEntity evaluation) {
        if (!RecalculationRecorder.eligible(evaluation)) {
            return;
        }
        // El llamador ya bloqueo la evaluacion: no invertir el orden de locks. La baja comprueba la cola bajo lock.
        contents.findChallengeIdById(evaluation.getContentId())
                .ifPresent(challengeId -> lifecycle.requireNotDeactivated(List.of(challengeId)));
        for (final EvaluationRevisionEntity preparation : preparations.findUnfinished(evaluation.getId())) {
            if (preparations.hasNewerConfirmed(evaluation.getId(), preparation.getRecalculationId())) {
                finish(preparation, RevisionStatus.DISCARDED);
                continue;
            }
            final List<EvaluationItemEntity> items = activeDetails(evaluation);
            final RecalculationEntity job = recalculations.findById(preparation.getRecalculationId()).orElseThrow();
            final EvaluationRevisionEntity candidate = RevisionStatus.PENDING.equals(preparation.getStatus())
                    || sameBase(preparation, evaluation, items) ? preparation : discardAndReplace(preparation);
            if (RevisionStatus.PENDING.equals(candidate.getStatus())) {
                prepare(candidate, job, evaluation, items);
            }
            if (RevisionStatus.PREPARING.equals(candidate.getStatus())) {
                apply(candidate, job, evaluation, items);
            }
        }
    }

    /**
     * B6: una primera nota no puede salir con una ponderacion pendiente de resolucion docente.
     * @param evaluation entrega bloqueada
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCompatible(final EvaluationEntity evaluation) {
        final List<EvaluationRevisionEntity> unfinished = preparations.findUnfinished(evaluation.getId());
        if (!unfinished.isEmpty()) {
            final List<Long> questions = unfinished.stream().filter(work -> work.getItemsSnapshot() != null)
                    .flatMap(work -> scorer.read(work.getItemsSnapshot()).stream())
                    .filter(score -> score.obtained() != null && score.obtained().compareTo(score.assigned()) > 0)
                    .map(RecalculationScorer.Score::contentItemId).distinct().sorted().toList();
            throw new TheoryException(TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED,
                    "El criterio pendiente requiere revisar los puntajes manuales", Map.of("contentItemIds", questions));
        }
    }

    private void prepare(final EvaluationRevisionEntity preparation, final RecalculationEntity job,
                         final EvaluationEntity evaluation, final List<EvaluationItemEntity> items) {
        if (job.getCriterionFingerprint().equals(evaluation.getCriterionFingerprint())) {
            complete(preparation);
            return;
        }
        final List<RecalculationScorer.Score> scores = scorer.prepare(job, evaluation, items);
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(candidateItems(evaluation, scores));
        preparation.setBaseGradeRevision(evaluation.getGradeRevision());
        preparation.setBaseSnapshot(scorer.snapshot(items));
        preparation.setItemsSnapshot(scorer.write(scores));
        preparation.setCriterionFingerprint(job.getCriterionFingerprint());
        preparation.setIncompatibleItems(consolidation.incompatibleManualItems().toString());
        if (consolidation.isCompatible() && revisions.hasManualTotalGrade(evaluation)) {
            preparation.setIncompatibleItems(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
            preparation.setStatus(RevisionStatus.INCOMPATIBLE);
        } else {
            preparation.setStatus(consolidation.isCompatible() ? RevisionStatus.PREPARING : RevisionStatus.INCOMPATIBLE);
        }
    }

    private void apply(final EvaluationRevisionEntity preparation, final RecalculationEntity job,
                       final EvaluationEntity evaluation, final List<EvaluationItemEntity> items) {
        final List<RecalculationScorer.Score> scores = scorer.read(preparation.getItemsSnapshot());
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(candidateItems(evaluation, scores));
        if (!consolidation.isCompatible()) {
            preparation.setStatus(RevisionStatus.INCOMPATIBLE);
            return;
        }
        if (revisions.hasManualTotalGrade(evaluation)) {
            preparation.setIncompatibleItems(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
            preparation.setStatus(RevisionStatus.INCOMPATIBLE);
            return;
        }
        final Map<Long, EvaluationItemEntity> byQuestion = items.stream()
                .collect(Collectors.toMap(EvaluationItemEntity::getContentItemId, Function.identity()));
        scores.forEach(score -> byQuestion.get(score.contentItemId()).applyRecalculatedScore(score.assigned(), score.obtained()));
        if (consolidation.isComplete()) {
            final GradeRevisionService.GradeConfirmation confirmation = revisions.confirm(evaluation,
                    new GradeRevisionService.GradeChange(consolidation.total(), RectificationOrigin.RECALCULATION,
                            job.getReason(), job.getActorId(), job.getOperationId()));
            if (confirmation.outcome() == GradeRevisionService.Outcome.RECTIFIED) {
                preparation.setGradeRevision(confirmation.gradeRevision());
            }
        }
        evaluation.setCriterionFingerprint(job.getCriterionFingerprint());
        complete(preparation);
    }

    private void complete(final EvaluationRevisionEntity preparation) {
        finish(preparation, RevisionStatus.CONFIRMED);
        preparations.discardEarlierConflicts(preparation.getEvaluationId(), preparation.getRecalculationId(), clock.instant());
    }

    private EvaluationRevisionEntity discardAndReplace(final EvaluationRevisionEntity obsolete) {
        finish(obsolete, RevisionStatus.DISCARDED);
        preparations.flush();
        final EvaluationRevisionEntity replacement = new EvaluationRevisionEntity();
        replacement.setRecalculationId(obsolete.getRecalculationId());
        replacement.setEvaluationId(obsolete.getEvaluationId());
        replacement.setCreatedAt(clock.instant());
        replacement.setStatus(RevisionStatus.PENDING);
        return preparations.save(replacement);
    }

    private List<EvaluationItemEntity> activeDetails(final EvaluationEntity evaluation) {
        return details.findByEvaluationId(evaluation.getId()).stream().filter(item -> !item.isDeleted()).toList();
    }

    private boolean sameBase(final EvaluationRevisionEntity preparation, final EvaluationEntity evaluation,
                             final List<EvaluationItemEntity> items) {
        return Objects.equals(preparation.getBaseGradeRevision(), evaluation.getGradeRevision())
                && Objects.equals(preparation.getBaseSnapshot(), scorer.snapshot(items));
    }

    private static List<EvaluationItemEntity> candidateItems(final EvaluationEntity evaluation,
                                                            final List<RecalculationScorer.Score> scores) {
        return scores.stream().map(score -> new EvaluationItemEntity(evaluation.getId(), score.contentItemId(),
                score.assigned(), score.obtained())).toList();
    }

    private static boolean processable(final EvaluationRevisionEntity preparation) {
        return !preparation.isDeleted() && (RevisionStatus.PENDING.equals(preparation.getStatus())
                || RevisionStatus.PREPARING.equals(preparation.getStatus()));
    }

    private void finish(final EvaluationRevisionEntity preparation, final String status) {
        preparation.setStatus(status);
        preparation.setCompletedAt(clock.instant());
    }
}

