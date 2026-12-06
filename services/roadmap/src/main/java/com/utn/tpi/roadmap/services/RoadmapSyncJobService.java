package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.web.ErrorCatalog;
import com.utn.tpi.roadmap.dtos.SyncJobDtos.SyncJobView;
import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.models.SyncJobStatus;
import com.utn.tpi.roadmap.repositories.RoadmapSyncJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Cola durable de sincronizaciones de unidades con Courses (T-37.2). El pedido
 * se encola y responde 202; un worker lo ejecuta y guarda el resumen. El job
 * vive en la base, así que un timeout del Gateway ya no pierde el trabajo.
 *
 * <p>Una cohorte tiene a lo sumo un job activo: lo impone el índice único de
 * {@code (course_cohort_id, active_slot)}. Si dos réplicas intentan encolar a
 * la vez, la que pierde recupera el job existente en otra transacción.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RoadmapSyncJobService {

    /** Repositorio de la cola. */
    private final RoadmapSyncJobRepository jobs;

    /** Parámetros de la cola. */
    private final SyncJobProperties properties;

    /** Reloj de la aplicación. */
    private final Clock clock;

    /** Transacciones explícitas para reintentar la lectura tras un choque de unicidad. */
    private final TransactionTemplate transactions;

    /** Estado HTTP de un error interno. */
    private static final int SERVER_ERROR = 500;

    /** Primer reintento, en segundos. */
    private static final long BASE_BACKOFF_SECONDS = 5L;

    /** Tope del reintento, en segundos. */
    private static final long MAX_BACKOFF_SECONDS = 120L;

    /** Exponente máximo del backoff. */
    private static final int MAX_BACKOFF_EXPONENT = 5;

    /**
     * Encola el sync de una cohorte, o devuelve el job activo o el de la misma
     * clave de idempotencia.
     *
     * @param courseCohortId cohorte
     * @param requestedBy usuario que lo pide
     * @param idempotencyKey clave del pedido, o null para generar una
     * @param traceId trace id del Gateway, o null
     * @return vista del job encolado o existente
     */
    public SyncJobView enqueue(UUID courseCohortId, UUID requestedBy, String idempotencyKey, String traceId) {
        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? UUID.randomUUID().toString()
                : idempotencyKey.trim();
        try {
            return Objects.requireNonNull(transactions.execute(
                    status -> enqueueInTransaction(courseCohortId, requestedBy, key, traceId)));
        } catch (DataIntegrityViolationException conflict) {
            log.info("Sync job de la cohorte {} ya estaba activo: se devuelve el existente", courseCohortId);
            return Objects.requireNonNull(transactions.execute(
                    status -> existingJob(courseCohortId, key)));
        }
    }

    private SyncJobView enqueueInTransaction(UUID courseCohortId, UUID requestedBy, String key, String traceId) {
        Optional<RoadmapSyncJobEntity> byKey = jobs.findByCourseCohortIdAndIdempotencyKey(courseCohortId, key);
        if (byKey.isPresent() && byKey.get().getStatus() != SyncJobStatus.FAILED) {
            return SyncJobView.of(byKey.get());
        }
        Optional<RoadmapSyncJobEntity> active = jobs
                .findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(courseCohortId);
        if (active.isPresent()) {
            return SyncJobView.of(active.get());
        }
        if (byKey.isPresent()) {
            RoadmapSyncJobEntity failed = byKey.get();
            failed.requeue(clock.instant());
            jobs.saveAndFlush(failed);
            log.info("Sync job fallido reencolado id={} cohort={} key={}", failed.getId(), courseCohortId, key);
            return SyncJobView.of(failed);
        }
        RoadmapSyncJobEntity job = RoadmapSyncJobEntity.queued(courseCohortId, key, requestedBy, traceId,
                clock.instant());
        jobs.saveAndFlush(job);
        log.info("Sync job encolado id={} cohort={} requestedBy={}", job.getId(), courseCohortId, requestedBy);
        return SyncJobView.of(job);
    }

    private SyncJobView existingJob(UUID courseCohortId, String key) {
        Optional<RoadmapSyncJobEntity> byKey = jobs.findByCourseCohortIdAndIdempotencyKey(courseCohortId, key);
        if (byKey.isPresent() && byKey.get().getStatus() != SyncJobStatus.FAILED) {
            return SyncJobView.of(byKey.get());
        }
        return jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(courseCohortId)
                .or(() -> byKey)
                // El job activo pudo terminar entre el choque de unicidad y esta lectura: se
                // devuelve el último de la cohorte en lugar de un 500.
                .or(() -> jobs.findFirstByCourseCohortIdOrderByRequestedAtDesc(courseCohortId))
                .map(SyncJobView::of)
                .orElseThrow(() -> new IllegalStateException("El sync job activo desapareció al releerlo"));
    }

    /**
     * Estado de un job de la cohorte. La autorización la resuelve el controlador por cohorte
     * (dueño o manager): el job puede haberlo pedido otro docente y debe poder consultarse.
     *
     * @param courseCohortId cohorte
     * @param jobId job
     * @return vista del job
     */
    @Transactional(readOnly = true)
    public SyncJobView status(UUID courseCohortId, UUID jobId) {
        return jobs.findByIdAndCourseCohortId(jobId, courseCohortId)
                .map(SyncJobView::of)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "sync.job-not-found", jobId));
    }

    /**
     * Ids de jobs listos para ejecutar.
     *
     * @return ids en orden de pedido
     */
    @Transactional(readOnly = true)
    public List<UUID> claimable() {
        return jobs.findClaimable(SyncJobStatus.QUEUED, SyncJobStatus.RUNNING, clock.instant(),
                properties.maxAttempts(), PageRequest.of(0, properties.batchSize()));
    }

    /**
     * Reclama un job para un worker.
     *
     * @param id job
     * @param worker id del worker
     * @return true si este worker lo ganó
     */
    @Transactional
    public boolean claim(UUID id, String worker) {
        Instant now = clock.instant();
        int claimed = jobs.claim(id, SyncJobStatus.RUNNING, SyncJobStatus.QUEUED, worker,
                now.plus(properties.lease()), now, properties.maxAttempts());
        return claimed == 1;
    }

    /**
     * Renueva el lease de los jobs de este worker.
     *
     * @param worker id del worker
     */
    @Transactional
    public void heartbeat(String worker) {
        Instant now = clock.instant();
        jobs.heartbeat(SyncJobStatus.RUNNING, worker, now.plus(properties.lease()), now);
    }

    /**
     * Carga un job.
     *
     * @param id job
     * @return el job, o null
     */
    @Transactional(readOnly = true)
    public RoadmapSyncJobEntity load(UUID id) {
        return jobs.findById(id).orElse(null);
    }

    /**
     * Marca el job como terminado bien.
     *
     * @param id job
     * @param worker worker que lo tiene tomado
     * @param summary resumen de la reconciliación
     */
    @Transactional
    public void complete(UUID id, String worker, SyncJobSummary summary) {
        RoadmapSyncJobEntity job = jobs.findById(id).orElse(null);
        if (job == null || job.getStatus() != SyncJobStatus.RUNNING
                || !worker.equals(job.getLockedBy())) {
            return;
        }
        job.complete(new RoadmapSyncJobEntity.SyncSummaryValues(summary.created(), summary.renamed(),
                summary.reordered(), summary.removed(), summary.remote()), clock.instant());
        log.info("Sync job {} terminado cohort={} created={} renamed={} removed={}", id,
                job.getCourseCohortId(), summary.created(), summary.renamed(), summary.removed());
    }

    /**
     * Registra un fallo y decide si se reintenta.
     *
     * @param id job
     * @param worker worker que lo tiene tomado
     * @param messageKey clave del error de negocio
     * @param args argumentos del error
     * @param httpStatus estado HTTP que lo describe
     */
    @Transactional
    public void fail(UUID id, String worker, String messageKey, Object[] args, int httpStatus) {
        RoadmapSyncJobEntity job = jobs.findById(id).orElse(null);
        if (job == null || job.getStatus() != SyncJobStatus.RUNNING
                || !worker.equals(job.getLockedBy())) {
            return;
        }
        String code = ErrorCatalog.resolve(messageKey, args).code();
        Instant now = clock.instant();
        boolean retryable = httpStatus >= SERVER_ERROR;
        if (retryable && job.getAttempts() < properties.maxAttempts()) {
            Instant retryAt = now.plus(backoff(job.getAttempts()));
            job.retry(code, httpStatus, retryAt);
            log.warn("Sync job {} falló ({}): reintento {} en {}", id, code, job.getAttempts(), retryAt);
            return;
        }
        job.fail(code, httpStatus, now);
        log.warn("Sync job {} falló definitivamente ({} tras {} intentos)", id, code, job.getAttempts());
    }

    /**
     * Devuelve a la cola un job reclamado cuyo task no llegó a ejecutarse (pool saturado). No
     * consume un intento y solo lo libera el worker dueño del lease, para no pisar a otro que ya
     * lo reclamó.
     *
     * @param id job
     * @param worker worker que lo tenía tomado
     */
    @Transactional
    public void release(UUID id, String worker) {
        jobs.release(id, SyncJobStatus.QUEUED, SyncJobStatus.RUNNING, worker);
    }

    /**
     * Marca FAILED los jobs que agotaron sus intentos y quedaron encolados o con el lease vencido.
     * Cubre el caso del worker que muere a mitad de un job: no se reclama para siempre.
     */
    @Transactional
    public void failExhausted() {
        jobs.failExhausted(SyncJobStatus.QUEUED, SyncJobStatus.RUNNING, SyncJobStatus.FAILED,
                clock.instant(), properties.maxAttempts(), "INTERNAL_ERROR");
    }

    /**
     * Borra los jobs terminales viejos: DONE después de la retención corta y FAILED después de la
     * larga. Sin esto la tabla y la clave de idempotencia crecen para siempre.
     */
    @Transactional
    public void cleanup() {
        Instant now = clock.instant();
        jobs.deleteFinishedBefore(SyncJobStatus.DONE, now.minus(properties.retentionDone()));
        jobs.deleteFinishedBefore(SyncJobStatus.FAILED, now.minus(properties.retentionFailed()));
    }

    /**
     * Espera entre intentos: 5 s, 10 s, 20 s… con tope de 2 minutos.
     *
     * @param attempts intentos consumidos
     * @return la espera
     */
    private static Duration backoff(int attempts) {
        int exponent = Math.max(0, Math.min(attempts - 1, MAX_BACKOFF_EXPONENT));
        return Duration.ofSeconds(Math.min(MAX_BACKOFF_SECONDS, BASE_BACKOFF_SECONDS * (1L << exponent)));
    }

    /**
     * Resumen mínimo de la reconciliación que guarda el job.
     *
     * @param created unidades y zonas creadas
     * @param renamed unidades renombradas
     * @param reordered unidades reordenadas
     * @param removed unidades dadas de baja
     * @param remote secciones activas de Courses
     */
    public record SyncJobSummary(int created, int renamed, int reordered, int removed, int remote) {
    }
}
