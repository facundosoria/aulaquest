package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.models.SyncJobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Acceso a la cola durable de sincronizaciones ({@code roadmap_sync_job}).
 * El reclamo es un UPDATE condicional: gana un solo worker y no necesita
 * {@code SKIP LOCKED}, así corre igual en Postgres y en H2.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface RoadmapSyncJobRepository extends JpaRepository<RoadmapSyncJobEntity, UUID> {

    /**
     * Job de una cohorte.
     *
     * @param id identificador
     * @param courseCohortId cohorte
     * @return el job, si existe y es de esa cohorte
     */
    Optional<RoadmapSyncJobEntity> findByIdAndCourseCohortId(UUID id, UUID courseCohortId);

    /**
     * Job activo de una cohorte (marca {@code active_slot} no nula).
     *
     * @param courseCohortId cohorte
     * @return el job activo, si hay
     */
    Optional<RoadmapSyncJobEntity> findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(
            UUID courseCohortId);

    /**
     * Job de un pedido idempotente dentro de su cohorte.
     *
     * @param courseCohortId cohorte
     * @param idempotencyKey clave
     * @return el job, si ya se pidió con esa clave en esa cohorte
     */
    Optional<RoadmapSyncJobEntity> findByCourseCohortIdAndIdempotencyKey(UUID courseCohortId,
                                                                         String idempotencyKey);

    /**
     * Último job de una cohorte, aunque ya haya terminado. Se usa al releer después de un choque
     * de unicidad: el job activo pudo terminar entre el choque y esta lectura.
     *
     * @param courseCohortId cohorte
     * @return el job más reciente, si la cohorte tiene alguno
     */
    Optional<RoadmapSyncJobEntity> findFirstByCourseCohortIdOrderByRequestedAtDesc(UUID courseCohortId);

    /**
     * Ids de jobs listos para ejecutar: encolados cuyo próximo intento venció,
     * o corridos cuyo lease venció (worker caído).
     *
     * @param queued estado encolado
     * @param running estado en ejecución
     * @param now momento actual
     * @param maxAttempts intentos máximos
     * @param page límite de jobs
     * @return ids en orden de pedido
     */
    @Query("select j.id from RoadmapSyncJobEntity j "
            + "where ((j.status = :queued and j.nextAttemptAt <= :now) "
            + "or (j.status = :running and j.lockedUntil < :now)) "
            + "and j.attempts < :maxAttempts order by j.requestedAt")
    List<UUID> findClaimable(@Param("queued") SyncJobStatus queued,
                             @Param("running") SyncJobStatus running,
                             @Param("now") Instant now,
                             @Param("maxAttempts") int maxAttempts,
                             Pageable page);

    /**
     * Reclama un job para un worker.
     *
     * @param id job
     * @param running estado en ejecución
     * @param queued estado encolado
     * @param worker id del worker
     * @param until vencimiento del lease
     * @param now momento actual
     * @param maxAttempts intentos máximos
     * @return 1 si lo ganó, 0 si otro lo tomó
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoadmapSyncJobEntity j set j.status = :running, j.lockedBy = :worker, "
            + "j.lockedUntil = :until, j.heartbeatAt = :now, "
            + "j.startedAt = coalesce(j.startedAt, :now), j.attempts = j.attempts + 1 "
            + "where j.id = :id and j.attempts < :maxAttempts "
            + "and ((j.status = :queued and j.nextAttemptAt <= :now) "
            + "or (j.status = :running and j.lockedUntil < :now))")
    int claim(@Param("id") UUID id,
              @Param("running") SyncJobStatus running,
              @Param("queued") SyncJobStatus queued,
              @Param("worker") String worker,
              @Param("until") Instant until,
              @Param("now") Instant now,
              @Param("maxAttempts") int maxAttempts);

    /**
     * Renueva el lease de los jobs que este worker está ejecutando.
     *
     * @param running estado en ejecución
     * @param worker id del worker
     * @param until nuevo vencimiento
     * @param now momento del latido
     * @return jobs renovados
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoadmapSyncJobEntity j set j.lockedUntil = :until, j.heartbeatAt = :now "
            + "where j.status = :running and j.lockedBy = :worker")
    int heartbeat(@Param("running") SyncJobStatus running,
                  @Param("worker") String worker,
                  @Param("until") Instant until,
                  @Param("now") Instant now);

    /**
     * Returns a claimed job to the queue when its task was rejected before running. It does not
     * consume an attempt, and only the worker that owns the lease can release it.
     *
     * @param id job
     * @param queued queued status
     * @param running running status
     * @param worker worker that owns the lease
     * @return 1 if it was released, 0 if another worker already reclaimed it
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoadmapSyncJobEntity j set j.status = :queued, j.lockedBy = null, "
            + "j.lockedUntil = null, j.heartbeatAt = null, "
            + "j.attempts = case when j.attempts > 0 then j.attempts - 1 else 0 end "
            + "where j.id = :id and j.status = :running and j.lockedBy = :worker")
    int release(@Param("id") UUID id,
                @Param("queued") SyncJobStatus queued,
                @Param("running") SyncJobStatus running,
                @Param("worker") String worker);

    /**
     * Marks as FAILED the jobs that already consumed all their attempts and are queued or have an
     * expired lease: a job that crashes the process is not reclaimed forever.
     *
     * @param queued queued status
     * @param running running status
     * @param failed failed status
     * @param now current moment
     * @param maxAttempts maximum attempts
     * @param code error code to record
     * @return rows updated
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoadmapSyncJobEntity j set j.status = :failed, j.finishedAt = :now, "
            + "j.activeSlot = null, j.lockedBy = null, j.lockedUntil = null, j.heartbeatAt = null, "
            + "j.lastErrorCode = :code, j.lastErrorStatus = 500 "
            + "where j.attempts >= :maxAttempts "
            + "and (j.status = :queued or (j.status = :running and j.lockedUntil < :now))")
    int failExhausted(@Param("queued") SyncJobStatus queued,
                      @Param("running") SyncJobStatus running,
                      @Param("failed") SyncJobStatus failed,
                      @Param("now") Instant now,
                      @Param("maxAttempts") int maxAttempts,
                      @Param("code") String code);

    /**
     * Deletes finished jobs older than a cutoff.
     *
     * @param status terminal status
     * @param cutoff moment before which they can go
     * @return rows deleted
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from RoadmapSyncJobEntity j where j.status = :status and j.finishedAt < :cutoff")
    int deleteFinishedBefore(@Param("status") SyncJobStatus status, @Param("cutoff") Instant cutoff);
}
