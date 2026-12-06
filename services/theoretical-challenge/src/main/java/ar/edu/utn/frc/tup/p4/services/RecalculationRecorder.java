package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.events.ContentPointsChanged;
import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** HU53-CA1, CI-71: el aviso sincrono se vuelve trabajo durable en la transaccion de la edicion. */
@Service
@RequiredArgsConstructor
public class RecalculationRecorder {

    /** Contenidos vivos afectados. */
    private final ContentRepository contents;
    /** Entregas ya persistidas al guardar; las futuras se corrigen directamente con HU52. */
    private final EvaluationRepository evaluations;
    /** Versiones de cualquier edad de la pregunta. */
    private final ItemVersionRepository versions;
    /** Pedidos en orden total. */
    private final RecalculationRepository recalculations;
    /** Preparaciones y cola por evaluacion. */
    private final EvaluationRevisionRepository revisions;
    /** Serializacion de la definicion. */
    private final RecalculationDefinition definitions;
    /** Lectura de las respuestas, con las mismas reglas que HU32. */
    private final GradingService grading;

    /** CUE-02: mismo lock que el archivado, antes de registrar cualquier trabajo. */
    private final ChallengeLifecycleService lifecycle;

    /**
     * Registra las entregas que respondieron alguna version de la pregunta.
     * @param event edicion ya autorizada
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(final RecalculationRequired event) {
        final Set<Long> answeredVersions = versions.findAllByItemIdOrderByVersionNumberAsc(event.itemId()).stream()
                .map(version -> version.getId()).collect(Collectors.toSet());
        final Change change = new Change(event.itemId(), event.previousVersionId(), event.newVersionId(),
                event.authorId(), event.reason(), event.requestedAt());
        for (final UUID contentId : contents.findActiveIdsUsingItem(event.itemId())) {
            record(contentId, change, answeredVersions);
        }
    }

    /**
     * Un cambio de ponderacion afecta todas las entregas no vacias.
     * @param event ponderacion guardada
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(final ContentPointsChanged event) {
        record(event.contentId(), new Change(null, null, null, event.actorId(),
                "Cambio de ponderacion del cuestionario", event.requestedAt()), Set.of());
    }

    /**
     * Mismo filtro del registro durable, sin escribir ni publicar eventos.
     * @param contentId version cuyo puntaje cambiaria
     * @return entregas elegibles y no vacias
     */
    @Transactional(readOnly = true)
    public long pointsImpact(final UUID contentId) {
        return evaluations.findByContentIdAndDeletedAtIsNull(contentId).stream()
                .filter(RecalculationRecorder::eligible)
                .filter(evaluation -> RecalculationSelection.touches(
                        grading.savedResponses(evaluation.getAnswersSnapshot()).keySet(), null, Set.of()))
                .count();
    }

    private void record(final UUID contentId, final Change change, final Set<Long> answeredVersions) {
        contents.findChallengeIdById(contentId).ifPresent(lifecycle::requireActive);
        final ContentEntity content = contents.lockById(contentId).orElseThrow();
        final List<EvaluationEntity> affected = evaluations.findByContentIdAndDeletedAtIsNull(contentId).stream()
                .filter(RecalculationRecorder::eligible)
                .filter(evaluation -> RecalculationSelection.touches(
                        grading.savedResponses(evaluation.getAnswersSnapshot()).keySet(), change.itemId(), answeredVersions))
                .toList();
        final String snapshot = definitions.write(definitions.capture(content));
        final RecalculationEntity job = new RecalculationEntity();
        job.setOperationId(UUID.randomUUID());
        job.setContentId(contentId);
        job.setItemId(change.itemId());
        job.setPreviousVersionId(change.previousVersionId());
        job.setNewVersionId(change.newVersionId());
        job.setActorId(change.actorId());
        job.setReason(change.reason() == null || change.reason().isBlank()
                ? "Cambio del criterio de correccion" : change.reason().trim());
        job.setRequestedAt(change.at());
        job.setDefinitionSnapshot(snapshot);
        job.setCriterionFingerprint(definitions.fingerprint(snapshot));
        job.setAffectedCount(affected.size());
        final RecalculationEntity saved = recalculations.save(job);
        revisions.saveAll(affected.stream().map(evaluation -> pending(saved, evaluation, change.at())).toList());
    }

    private static EvaluationRevisionEntity pending(final RecalculationEntity job,
                                                    final EvaluationEntity evaluation, final Instant at) {
        final EvaluationRevisionEntity revision = new EvaluationRevisionEntity();
        revision.setRecalculationId(job.getId());
        revision.setEvaluationId(evaluation.getId());
        revision.setStatus(RevisionStatus.PENDING);
        revision.setCreatedAt(at);
        return revision;
    }

    /**
     * Los cierres sin nota y entregas vacias no se reabren.
     * @param evaluation entrega
     * @return si aun corresponde corregir
     */
    public static boolean eligible(final EvaluationEntity evaluation) {
        return RecalculationSelection.eligible(evaluation.isDeleted(), evaluation.getStatus(), evaluation.getGrade(),
                evaluation.getEngineExpiredAt(), evaluation.getEngineRejectedAt());
    }

    /**
     * Contexto original de la edicion, independiente de quien ejecute el worker.
     * @param itemId pregunta o null al cambiar ponderacion
     * @param previousVersionId version anterior
     * @param newVersionId version creada
     * @param actorId identidad autorizada original
     * @param reason motivo recibido
     * @param at instante de la edicion
     */
    private record Change(Long itemId, Long previousVersionId, Long newVersionId, String actorId, String reason, Instant at) {
    }
}

