package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.models.SyncJobStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Vista pública de un trabajo de sincronización de unidades (T-37.2).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.MissingStaticMethodInNonInstantiatableClass"})
public final class SyncJobDtos {

    private SyncJobDtos() {
    }

    /**
     * Estado y resultado de un job.
     *
     * @param id identificador del job
     * @param courseCohortId cohorte
     * @param status estado actual
     * @param requestedAt momento del pedido
     * @param startedAt momento de inicio, o null
     * @param finishedAt momento de fin, o null
     * @param attempts intentos consumidos
     * @param lastErrorCode código del último fallo, o null
     * @param lastErrorStatus estado HTTP del último fallo, o null
     * @param summary resumen de la reconciliación (ceros hasta que termina)
     */
    public record SyncJobView(UUID id,
                              @JsonProperty("course_cohort_id") UUID courseCohortId,
                              SyncJobStatus status,
                              @JsonProperty("requested_at") Instant requestedAt,
                              @JsonProperty("started_at") Instant startedAt,
                              @JsonProperty("finished_at") Instant finishedAt,
                              int attempts,
                              @JsonProperty("last_error_code") String lastErrorCode,
                              @JsonProperty("last_error_status") Integer lastErrorStatus,
                              Summary summary) {

        /**
         * Resumen de la reconciliación.
         *
         * @param created unidades y zonas creadas
         * @param renamed unidades renombradas
         * @param reordered unidades reordenadas
         * @param removed unidades dadas de baja
         * @param remote secciones activas de Courses
         */
        public record Summary(int created, int renamed, int reordered, int removed, int remote) {
        }

        /**
         * Arma la vista desde la entidad.
         *
         * @param job job persistido
         * @return la vista pública
         */
        public static SyncJobView of(RoadmapSyncJobEntity job) {
            return new SyncJobView(job.getId(), job.getCourseCohortId(), job.getStatus(), job.getRequestedAt(),
                    job.getStartedAt(), job.getFinishedAt(), job.getAttempts(), job.getLastErrorCode(),
                    job.getLastErrorStatus(), new Summary(job.getCreated(), job.getRenamed(), job.getReordered(),
                    job.getRemoved(), job.getRemote()));
        }
    }
}
