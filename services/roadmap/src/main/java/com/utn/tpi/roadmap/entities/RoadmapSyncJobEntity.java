package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.SyncJobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code roadmap_sync_job}: cola durable de sincronizaciones de unidades
 * con Courses (T-37.2). El trabajo vive en Postgres para que un timeout del
 * Gateway no lo pierda y para que varias réplicas puedan repartirlo.
 *
 * <p>{@code activeSlot} vale el id de la cohorte mientras el job está
 * {@code QUEUED} o {@code RUNNING}, y {@code null} cuando termina. Con
 * {@code (course_cohort_id, active_slot)} único, una cohorte tiene a lo sumo
 * un job activo; los terminados no chocan entre sí porque los {@code null} no
 * participan de la unicidad.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "roadmap_sync_job")
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class RoadmapSyncJobEntity {

    /** Width of the status column. */
    private static final int STATUS_LENGTH = 16;
    /** Width of the idempotency key and worker id columns. */
    private static final int KEY_LENGTH = 128;
    /** Width of the trace id and error code columns. */
    private static final int CODE_LENGTH = 64;

    /** Identificador del job. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Organización dueña del job, para correrlo fuera de una request. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte cuyo roadmap se sincroniza. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Estado actual. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private SyncJobStatus status;

    /** Clave de idempotencia del pedido. */
    @Column(name = "idempotency_key", nullable = false, length = KEY_LENGTH)
    private String idempotencyKey;

    /** Usuario que pidió el job (el que después puede consultarlo). */
    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    /** Trace id del Gateway, para correlacionar con sus logs. */
    @Column(name = "trace_id", length = CODE_LENGTH)
    private String traceId;

    /** Momento del pedido. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** Momento en que un worker lo empezó a ejecutar. */
    @Column(name = "started_at")
    private Instant startedAt;

    /** Momento en que llegó a un estado terminal. */
    @Column(name = "finished_at")
    private Instant finishedAt;

    /** Intentos consumidos, incluido el actual. */
    @Column(nullable = false)
    private int attempts;

    /** Código del último fallo, tal como lo devuelve el contrato. */
    @Column(name = "last_error_code", length = CODE_LENGTH)
    private String lastErrorCode;

    /** Estado HTTP del último fallo. */
    @Column(name = "last_error_status")
    private Integer lastErrorStatus;

    /** Unidades y zonas creadas. */
    @Column(nullable = false)
    private int created;

    /** Unidades renombradas. */
    @Column(nullable = false)
    private int renamed;

    /** Unidades reordenadas. */
    @Column(nullable = false)
    private int reordered;

    /** Unidades dadas de baja. */
    @Column(nullable = false)
    private int removed;

    /** Secciones activas que devolvió Courses. */
    @Column(nullable = false)
    private int remote;

    /** Worker que lo tiene tomado. */
    @Column(name = "locked_by", length = KEY_LENGTH)
    private String lockedBy;

    /** Vencimiento del lease del worker. */
    @Column(name = "locked_until")
    private Instant lockedUntil;

    /** Último latido del worker. */
    @Column(name = "heartbeat_at")
    private Instant heartbeatAt;

    /** Momento a partir del cual se puede reintentar. */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    /** Cohorte mientras está activo; null cuando termina. */
    @Column(name = "active_slot")
    private UUID activeSlot;

    /**
     * Crea un job encolado.
     *
     * @param courseCohortId cohorte
     * @param idempotencyKey clave del pedido
     * @param requestedBy usuario que lo pidió
     * @param traceId trace id del Gateway, o null
     * @param now momento del alta
     * @return el job en estado {@code QUEUED}
     */
    public static RoadmapSyncJobEntity queued(UUID courseCohortId, String idempotencyKey,
                                              UUID requestedBy, String traceId, Instant now) {
        RoadmapSyncJobEntity job = new RoadmapSyncJobEntity();
        job.courseCohortId = courseCohortId;
        job.status = SyncJobStatus.QUEUED;
        job.idempotencyKey = idempotencyKey;
        job.requestedBy = requestedBy;
        job.traceId = traceId;
        job.requestedAt = now;
        job.nextAttemptAt = now;
        job.activeSlot = courseCohortId;
        return job;
    }

    /**
     * Marca el job como terminado bien.
     *
     * @param summary resumen de la reconciliación
     * @param now momento de fin
     */
    public void complete(SyncSummaryValues summary, Instant now) {
        this.status = SyncJobStatus.DONE;
        this.finishedAt = now;
        this.activeSlot = null;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.heartbeatAt = null;
        this.lastErrorCode = null;
        this.lastErrorStatus = null;
        this.created = summary.created();
        this.renamed = summary.renamed();
        this.reordered = summary.reordered();
        this.removed = summary.removed();
        this.remote = summary.remote();
    }

    /**
     * Marca el job como fallido y terminal.
     *
     * @param code código del contrato
     * @param httpStatus estado HTTP
     * @param now momento de fin
     */
    public void fail(String code, int httpStatus, Instant now) {
        this.status = SyncJobStatus.FAILED;
        this.finishedAt = now;
        this.activeSlot = null;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.heartbeatAt = null;
        this.lastErrorCode = code;
        this.lastErrorStatus = httpStatus;
    }

    /**
     * Devuelve el job a la cola para reintentarlo más tarde.
     *
     * @param code código del contrato
     * @param httpStatus estado HTTP
     * @param retryAt momento del próximo intento
     */
    public void retry(String code, int httpStatus, Instant retryAt) {
        this.status = SyncJobStatus.QUEUED;
        this.nextAttemptAt = retryAt;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.heartbeatAt = null;
        this.lastErrorCode = code;
        this.lastErrorStatus = httpStatus;
    }

    /**
     * Vuelve a encolar un job terminal que falló, conservando su fila y su
     * clave de idempotencia. Un pedido nuevo con la misma clave puede así
     * reintentar el sync en vez de recibir para siempre el fallo anterior.
     *
     * @param now momento del nuevo pedido
     */
    public void requeue(Instant now) {
        this.status = SyncJobStatus.QUEUED;
        this.activeSlot = courseCohortId;
        this.attempts = 0;
        this.nextAttemptAt = now;
        this.finishedAt = null;
        this.startedAt = null;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.heartbeatAt = null;
        this.lastErrorCode = null;
        this.lastErrorStatus = null;
        this.created = 0;
        this.renamed = 0;
        this.reordered = 0;
        this.removed = 0;
        this.remote = 0;
    }

    /**
     * Resumen de una reconciliación, en los valores que guarda el job.
     *
     * @param created unidades y zonas creadas
     * @param renamed unidades renombradas
     * @param reordered unidades reordenadas
     * @param removed unidades dadas de baja
     * @param remote secciones activas de Courses
     */
    public record SyncSummaryValues(int created, int renamed, int reordered, int removed, int remote) {
    }
}
