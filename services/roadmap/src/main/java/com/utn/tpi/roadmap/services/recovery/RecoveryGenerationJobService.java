package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.CandidateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.FailureRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.JobView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RegenerateMode;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RegenerateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.SaveDraftRequest;
import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.RecoveryCandidateSource;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Estados y acciones de la recuperación automática. El front genera el desafío
 * con la sesión del docente; el backend guarda la propuesta, la publica y crea
 * o amplía el pool de la sección.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException", "PMD.GodClass"})
public class RecoveryGenerationJobService {

    /** Tope de jobs que devuelve la lista. */
    private static final int MAX_LISTED_JOBS = 50;

    /**
     * Cuánto queda reservado un job que toma el reintento: alcanza de sobra para la
     * consulta al Motor, y si la instancia se cae otra lo retoma al vencer.
     */
    private static final Duration PUBLISH_LEASE = Duration.ofMinutes(2);

    /** Motivo genérico de una publicación que falló y se vuelve a intentar. */
    private static final String PUBLISH_FAILED = "recovery.publish-failed";

    /** Desafío que el Motor no devolvió: puede ser una respuesta vacía pasajera. */
    private static final String CHALLENGE_UNKNOWN = "node.challenge-unknown";

    /** Jobs de recuperación. */
    private final RecoveryGenerationJobRepository jobs;

    /** Candidatos del pool. */
    private final RecoveryChallengeCandidateRepository candidates;

    /** Nodo, pool y publicación. */
    private final RecoveryProvisioningService provisioning;

    /** Parámetros de reintentos. */
    private final RecoveryProperties properties;

    /** Reloj de la aplicación. */
    private final Clock clock;

    /** SSE por curso. */
    private final RecoveryStreamService stream;

    /** Transacciones cortas de la publicación, con el Motor siempre afuera. */
    private final TransactionTemplate writes;

    /**
     * Jobs de una cohorte para la vista del staff.
     * @param courseCohortId cohorte
     * @return jobs del más nuevo al más viejo
     */
    @Transactional(readOnly = true)
    public List<JobView> list(UUID courseCohortId) {
        return jobs.findByCourseCohortIdOrderByCreatedAtDesc(courseCohortId).stream()
                .limit(MAX_LISTED_JOBS)
                .map(this::view)
                .toList();
    }

    /**
     * Job manual desde "Nuevo desafío": la modalidad es teórica mientras el práctico está oculto.
     * @param sectionId sección
     * @param professorId docente que lo pide
     * @return el job activo, nuevo o existente
     */
    @Transactional
    public JobView manual(UUID sectionId, UUID professorId) {
        // The automatic recovery is a theoretical quiz while the practical flow is hidden.
        RecoveryGenerationJobEntity job = provisioning.createManualJob(
                sectionId, RecoveryModality.THEORETICAL, professorId);
        return view(job);
    }

    /**
     * Cohorte del job, para autorizar por curso.
     * @param jobId job
     * @return la cohorte
     */
    @Transactional(readOnly = true)
    public UUID cohortOf(UUID jobId) {
        return requireJob(jobId).getCourseCohortId();
    }

    /**
     * El front empezó a generar.
     * @param jobId job
     * @return la vista actualizada
     */
    @Transactional
    public JobView generationStarted(UUID jobId) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        job.setStatus(RecoveryJobStatus.GENERATING);
        job.setCurrentChallengeId(null);
        job.setErrorCode(null);
        job.setNextAttemptAt(null);
        touch(job);
        emit(job);
        return view(job);
    }

    /**
     * El front terminó una propuesta y la deja para revisión.
     * @param jobId job
     * @param request desafío generado
     * @return la vista actualizada
     */
    @Transactional
    public JobView candidateReady(UUID jobId, CandidateRequest request) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        UUID challengeId = requireChallenge(request == null ? null : request.challengeId(), job);
        upsertCandidate(job, challengeId, request.title(), RecoveryCandidateStatus.DRAFT);
        job.setCurrentChallengeId(challengeId);
        job.setStatus(RecoveryJobStatus.READY_FOR_REVIEW);
        job.setAttempts(0);
        job.setErrorCode(null);
        job.setNextAttemptAt(null);
        touch(job);
        emit(job);
        stream.publish(job.getCourseCohortId(), "recovery_review_required",
                Map.of("section_id", job.getSectionId(), "job_id", job.getId(),
                        "challenge_id", challengeId, "modality", job.getModality()));
        return view(job);
    }

    /**
     * Guarda la propuesta actual como borrador y deja el job listo para generar
     * otra. No crea nodo ni publica nada.
     * @param jobId job
     * @param request desafío actual, opcional si el job ya lo conoce
     * @return la vista actualizada
     */
    @Transactional
    public JobView saveDraft(UUID jobId, SaveDraftRequest request) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        UUID challengeId = request != null && request.challengeId() != null
                ? request.challengeId()
                : job.getCurrentChallengeId();
        challengeId = requireChallenge(challengeId, job);
        upsertCandidate(job, challengeId, request == null ? null : request.title(),
                RecoveryCandidateStatus.DRAFT);
        job.setStatus(RecoveryJobStatus.DRAFT_SAVED);
        job.setCurrentChallengeId(null);
        job.setErrorCode(null);
        job.setNextAttemptAt(null);
        touch(job);
        emit(job);
        return view(job);
    }

    /**
     * Regenera la propuesta: mismo tipo u otro, guardando o descartando la actual.
     * @param jobId job
     * @param request modo y si conserva la actual
     * @return la vista actualizada, en cola para generar
     */
    @Transactional
    public JobView regenerate(UUID jobId, RegenerateRequest request) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        RegenerateMode mode = request == null || request.mode() == null ? RegenerateMode.SAME : request.mode();
        boolean keepCurrent = request != null && request.keepCurrent();
        UUID current = job.getCurrentChallengeId();
        if (current != null) {
            if (keepCurrent) {
                upsertCandidate(job, current, null, RecoveryCandidateStatus.DRAFT);
            } else {
                discard(job, current);
            }
        }
        if (mode == RegenerateMode.OTHER) {
            job.setModality(job.getModality().other());
        }
        job.setStatus(RecoveryJobStatus.QUEUED);
        job.setCurrentChallengeId(null);
        job.setAttempts(0);
        job.setErrorCode(null);
        job.setNextAttemptAt(null);
        touch(job);
        emit(job);
        return view(job);
    }

    /**
     * El docente lo retoma más tarde.
     * @param jobId job
     * @return la vista actualizada
     */
    @Transactional
    public JobView defer(UUID jobId) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        job.setStatus(RecoveryJobStatus.DEFERRED);
        job.setNextAttemptAt(null);
        touch(job);
        emit(job);
        return view(job);
    }

    /**
     * Retoma un job omitido, fallido o agotado. Si ya hay un desafío publicado
     * por reintentar, vuelve a publicar; si no, pide una generación nueva.
     * @param jobId job
     * @return la vista actualizada
     */
    @Transactional
    public JobView resume(UUID jobId) {
        // Igual que la publicación manual: mientras un reintento tiene la reserva,
        // retomar le borraría la reserva y descartaría lo que ya validó el Motor.
        RecoveryGenerationJobEntity job = requireManualPublish(lockJob(jobId));
        job.setAttempts(0);
        job.setErrorCode(null);
        if (job.getCurrentChallengeId() != null) {
            job.setStatus(RecoveryJobStatus.PUBLISHING);
            job.setNextAttemptAt(clock.instant());
        } else {
            job.setStatus(RecoveryJobStatus.QUEUED);
            job.setNextAttemptAt(null);
        }
        touch(job);
        emit(job);
        return view(job);
    }

    /**
     * El front agotó sus reintentos de generación.
     * @param jobId job
     * @param request error reportado, opcional
     * @return la vista actualizada
     */
    @Transactional
    public JobView generationFailed(UUID jobId, FailureRequest request) {
        RecoveryGenerationJobEntity job = requireActive(jobId);
        String code = request == null || request.errorCode() == null ? "recovery.generation-failed"
                : request.errorCode();
        scheduleFailure(job, code);
        emit(job);
        return view(job);
    }

    /**
     * Cancela la recuperación y libera la sección.
     * @param jobId job
     * @return la vista actualizada
     */
    @Transactional
    public JobView cancel(UUID jobId) {
        // Bloquea el job como el reintento: si este ya lo cerró en DONE, el
        // cancelar lo ve terminal y no pisa el nodo recién creado.
        RecoveryGenerationJobEntity job = lockJob(jobId);
        if (job.getStatus().isTerminal()) {
            return view(job);
        }
        job.finish(RecoveryJobStatus.CANCELLED, clock.instant());
        emit(job);
        return view(job);
    }

    /**
     * Bloquea el job activo de una sección, si hay uno. Quien también necesite el lock del
     * roadmap tiene que llamarlo antes: publicar toma el job y después el roadmap.
     * @param sectionId sección
     * @return el job bloqueado hasta el fin de la transacción, o vacío
     */
    @Transactional
    public Optional<UUID> lockActiveJobOfSection(UUID sectionId) {
        return jobs.findFirstBySectionIdAndActiveSlotIsNotNullOrderByCreatedAtDesc(sectionId)
                .map(job -> lockJob(job.getId()).getId());
    }

    /**
     * Publica el desafío revisado y crea o amplía la recuperación.
     * @param jobId job
     * @param challengeId desafío publicado en el Motor
     * @param title título visible, opcional
     * @param reviewer docente que publica
     * @return la vista actualizada
     */
    public JobView publish(UUID jobId, UUID challengeId, String title, UUID reviewer) {
        // Primero consulta al Motor sin transacción; después escribe en una
        // transacción corta con el job bloqueado, así el reintento automático
        // no lo cierra al mismo tiempo. Si un reintento tiene el job reservado,
        // el pedido manual no lo pisa: responde 409 y el docente recarga.
        RecoveryGenerationJobEntity snapshot = requireManualPublish(requireJob(jobId));
        try {
            provisioning.requirePublishable(snapshot, challengeId);
            return writes.execute(status -> {
                RecoveryGenerationJobEntity job = requireManualPublish(lockJob(jobId));
                startPublishing(job, challengeId, reviewer);
                provisioning.publish(job, challengeId, title, reviewer);
                job.finish(RecoveryJobStatus.DONE, clock.instant());
                emit(job);
                return view(job);
            });
        } catch (ApiException clientError) {
            if (clientError.getStatusCode().is4xxClientError()) {
                throw clientError;
            }
            return recordPublishFailure(jobId, challengeId, reviewer, clientError.getMessageKey());
        } catch (RuntimeException failure) {
            log.warn("No se pudo publicar la recuperación {}: {}", jobId, failure.getMessage());
            return recordPublishFailure(jobId, challengeId, reviewer, PUBLISH_FAILED);
        }
    }

    /**
     * Reintenta las publicaciones vencidas de la organización del contexto.
     * @return cantidad de jobs que esta instancia reservó y procesó
     */
    public int retryPending() {
        // Cada job se reserva antes de consultar al Motor y se escribe en su propia
        // transacción corta: otra instancia que corra a la vez saltea los reservados,
        // y una caída del Motor no retiene conexiones de la base.
        int processed = 0;
        for (UUID jobId : jobs.findDueIds(RecoveryJobStatus.PUBLISHING, clock.instant())) {
            // La reserva va dentro del try: si falla una (un timeout de lock, un
            // corte breve de la base), los demás jobs vencidos se procesan igual.
            try {
                UUID leaseId = claim(jobId);
                if (leaseId == null) {
                    continue;
                }
                processed++;
                retryClaimed(jobId, leaseId);
            } catch (RuntimeException failure) {
                log.warn("No se pudo registrar el reintento de publicación {}: {}", jobId, failure.getMessage());
            }
        }
        return processed;
    }

    private UUID claim(UUID jobId) {
        Instant now = clock.instant();
        UUID leaseId = UUID.randomUUID();
        Integer claimed = writes.execute(status -> jobs.claimDue(jobId, now, now.plus(PUBLISH_LEASE), leaseId));
        return claimed != null && claimed == 1 ? leaseId : null;
    }

    private void retryClaimed(UUID jobId, UUID leaseId) {
        RecoveryGenerationJobEntity snapshot = requireJob(jobId);
        UUID challengeId = snapshot.getCurrentChallengeId();
        if (challengeId == null) {
            writes.executeWithoutResult(status ->
                    exhaust(lockJob(jobId), leaseId, null, "recovery.challenge-required"));
            return;
        }
        try {
            provisioning.requirePublishable(snapshot, challengeId);
            writes.executeWithoutResult(status -> {
                RecoveryGenerationJobEntity job = lockJob(jobId);
                if (stillOwned(job, leaseId, challengeId)) {
                    provisioning.publish(job, challengeId, null, job.getReviewedBy());
                    job.finish(RecoveryJobStatus.DONE, clock.instant());
                    emit(job);
                }
            });
        } catch (ApiException clientError) {
            if (!isDefinitive(clientError)) {
                scheduleRetryFailure(jobId, leaseId, challengeId, clientError);
                return;
            }
            // Sin publicar, de otro tipo o archivado no cambia solo: reintentarlo
            // gastaría los intentos para nada. Se agota con ese motivo y el docente
            // lo retoma o elige otro (DEC-015).
            log.warn("Reintento de publicación {} rechazado: {}", jobId, clientError.getMessageKey());
            writes.executeWithoutResult(status ->
                    exhaust(lockJob(jobId), leaseId, challengeId, clientError.getMessageKey()));
        } catch (RuntimeException failure) {
            scheduleRetryFailure(jobId, leaseId, challengeId, failure);
        }
    }

    // Solo node.challenge-unknown puede ser pasajero: el Motor también lo da con
    // una respuesta vacía momentánea, así que cuenta como intento fallido. El resto
    // de los 4xx (sección borrada incluida) es definitivo.
    private static boolean isDefinitive(ApiException error) {
        return error.getStatusCode().is4xxClientError()
                && !CHALLENGE_UNKNOWN.equals(error.getMessageKey());
    }

    private void scheduleRetryFailure(UUID jobId, UUID leaseId, UUID challengeId, RuntimeException failure) {
        log.warn("Reintento de publicación {} falló: {}", jobId, failure.getMessage());
        // Al agotarse los intentos queda el motivo del último error, no el genérico.
        String reason = failure instanceof ApiException apiError ? apiError.getMessageKey() : PUBLISH_FAILED;
        writes.executeWithoutResult(status -> {
            RecoveryGenerationJobEntity job = lockJob(jobId);
            if (stillOwned(job, leaseId, challengeId)) {
                boolean lastAttempt = job.getAttempts() + 1 >= properties.maxAttempts();
                scheduleFailure(job, lastAttempt ? reason : PUBLISH_FAILED);
                emit(job);
            }
        });
    }

    // Mientras respondía el Motor, el docente pudo publicar (aunque sea el mismo
    // desafío y aunque haya fallado), cancelar o elegir otro. Toda escritura del
    // job borra la reserva, así que si el id no coincide lo que validó este
    // reintento ya no vale: no se toca el job y, si sigue pendiente, lo toma el
    // próximo reintento.
    private static boolean stillOwned(RecoveryGenerationJobEntity job, UUID leaseId, UUID challengeId) {
        return job.getStatus() == RecoveryJobStatus.PUBLISHING
                && leaseId.equals(job.getPublishLeaseId())
                && Objects.equals(job.getCurrentChallengeId(), challengeId);
    }

    private void exhaust(RecoveryGenerationJobEntity job, UUID leaseId, UUID challengeId, String errorCode) {
        if (!stillOwned(job, leaseId, challengeId)) {
            return;
        }
        job.setStatus(RecoveryJobStatus.EXHAUSTED);
        job.setErrorCode(errorCode);
        job.setNextAttemptAt(null);
        touch(job);
        stream.publish(job.getCourseCohortId(), "recovery_retry_exhausted", view(job));
    }

    private JobView recordPublishFailure(UUID jobId, UUID challengeId, UUID reviewer, String errorCode) {
        return writes.execute(status -> {
            RecoveryGenerationJobEntity job = requireManualPublish(lockJob(jobId));
            startPublishing(job, challengeId, reviewer);
            scheduleFailure(job, errorCode);
            emit(job);
            return view(job);
        });
    }

    private void startPublishing(RecoveryGenerationJobEntity job, UUID challengeId, UUID reviewer) {
        job.setStatus(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        job.setReviewedBy(reviewer);
        job.setErrorCode(null);
        job.setNextAttemptAt(null);
        touch(job);
    }

    private RecoveryGenerationJobEntity lockJob(UUID jobId) {
        return jobs.findByIdForUpdate(jobId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "recovery.job-not-found", jobId));
    }

    // El pedido del docente (publicar o retomar) no toca un job cerrado ni uno que
    // un reintento tiene reservado; una reserva vencida sí se puede pisar, y al
    // escribir la borra para que ese reintento descarte su resultado.
    private RecoveryGenerationJobEntity requireManualPublish(RecoveryGenerationJobEntity job) {
        if (job.getStatus().isTerminal() || job.isLeased(clock.instant())) {
            throw conflict(job.getId());
        }
        return job;
    }

    private void scheduleFailure(RecoveryGenerationJobEntity job, String errorCode) {
        Instant now = clock.instant();
        job.setAttempts(job.getAttempts() + 1);
        job.setErrorCode(errorCode);
        job.touch(now);
        if (job.getAttempts() >= properties.maxAttempts()) {
            job.setStatus(RecoveryJobStatus.EXHAUSTED);
            job.setNextAttemptAt(null);
            stream.publish(job.getCourseCohortId(), "recovery_retry_exhausted", view(job));
            return;
        }
        job.setNextAttemptAt(now.plus(properties.retryDelay(job.getAttempts())));
        if (job.getCurrentChallengeId() != null) {
            job.setStatus(RecoveryJobStatus.PUBLISHING);
        } else {
            job.setStatus(RecoveryJobStatus.FAILED);
        }
    }

    private RecoveryChallengeCandidateEntity upsertCandidate(RecoveryGenerationJobEntity job, UUID challengeId,
                                                             String title, RecoveryCandidateStatus status) {
        Instant now = clock.instant();
        RecoveryChallengeCandidateEntity candidate = candidates
                .findBySectionIdAndChallengeId(job.getSectionId(), challengeId)
                .orElseGet(() -> candidates.save(RecoveryChallengeCandidateEntity.of(
                        job.getCourseCohortId(), job.getRoadmapId(), job.getSectionId(), job.getId(),
                        challengeId, title, job.getModality(), RecoveryCandidateSource.GENERATED,
                        status, now)));
        if (candidate.getStatus() == RecoveryCandidateStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "recovery.candidate-archived", challengeId);
        }
        if (candidate.getStatus() != RecoveryCandidateStatus.PUBLISHED) {
            candidate.setStatus(status);
        }
        if (title != null && !title.isBlank()) {
            candidate.setTitle(title.trim());
        }
        candidate.setJobId(job.getId());
        candidate.setUpdatedAt(now);
        return candidate;
    }

    private void discard(RecoveryGenerationJobEntity job, UUID challengeId) {
        candidates.findBySectionIdAndChallengeId(job.getSectionId(), challengeId)
                .filter(candidate -> candidate.getStatus() == RecoveryCandidateStatus.DRAFT)
                .ifPresent(candidate -> candidate.discard(clock.instant()));
    }

    private RecoveryGenerationJobEntity requireJob(UUID jobId) {
        return jobs.findById(jobId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "recovery.job-not-found", jobId));
    }

    // Toda escritura del docente toma el mismo lock que el reintento, así ninguna
    // pisa con una copia vieja lo que el otro ya confirmó.
    private RecoveryGenerationJobEntity requireActive(UUID jobId) {
        RecoveryGenerationJobEntity job = lockJob(jobId);
        if (!job.getStatus().isActive()) {
            throw conflict(jobId);
        }
        return job;
    }

    private static UUID requireChallenge(UUID challengeId, RecoveryGenerationJobEntity job) {
        if (challengeId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "recovery.challenge-required", job.getId());
        }
        return challengeId;
    }

    private static ApiException conflict(UUID jobId) {
        return new ApiException(HttpStatus.CONFLICT, "recovery.job-conflict", jobId);
    }

    private void touch(RecoveryGenerationJobEntity job) {
        job.touch(clock.instant());
    }

    private void emit(RecoveryGenerationJobEntity job) {
        stream.publish(job.getCourseCohortId(), "recovery_job_updated", view(job));
    }

    private JobView view(RecoveryGenerationJobEntity job) {
        return JobView.of(job, clock.instant());
    }
}
