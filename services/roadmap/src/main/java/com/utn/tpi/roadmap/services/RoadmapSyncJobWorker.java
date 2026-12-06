package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.services.CourseSectionSyncService.SyncSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Worker de la cola de sincronizaciones (T-37.2). Reclama jobs con un UPDATE
 * condicional (gana uno solo), los ejecuta en un pool propio y renueva su
 * lease con un latido. Varias réplicas pueden correrlo a la vez.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class RoadmapSyncJobWorker {

    /** Cola y estado de los jobs. */
    private final RoadmapSyncJobService jobs;

    /** Reconciliación real con Courses. */
    private final CourseSectionSyncService syncService;

    /** Parámetros de la cola. */
    private final SyncJobProperties properties;

    /** Pool propio, separado de los hilos HTTP. */
    private final TaskExecutor executor;

    /** Organizaciones con trabajo, leídas sin sesión Hibernate. */
    private final SyncJobOrganizations organizations;

    /** Identidad de esta instancia como worker. */
    private final String workerId = UUID.randomUUID().toString();

    /** HTTP status de un fallo inesperado. */
    private static final int INTERNAL_ERROR_STATUS = 500;

    /**
     * Crea el worker.
     *
     * @param jobQueue cola
     * @param courseSync reconciliación
     * @param jobProperties parámetros
     * @param syncExecutor pool de ejecución
     * @param jobOrganizations organizaciones con trabajo
     */
    public RoadmapSyncJobWorker(RoadmapSyncJobService jobQueue, CourseSectionSyncService courseSync,
                                SyncJobProperties jobProperties,
                                @Qualifier(SyncJobSchedulingConfig.EXECUTOR) TaskExecutor syncExecutor,
                                SyncJobOrganizations jobOrganizations) {
        this.jobs = jobQueue;
        this.syncService = courseSync;
        this.properties = jobProperties;
        this.executor = syncExecutor;
        this.organizations = jobOrganizations;
    }

    /**
     * Busca jobs listos y los despacha al pool.
     */
    @Scheduled(fixedDelayString = "${app.sync.jobs.poll-ms:2000}",
            initialDelayString = "${app.sync.jobs.initial-delay-ms:5000}")
    public void dispatch() {
        if (!properties.enabled()) {
            return;
        }
        for (UUID organizationId : organizations.withActiveJobs()) {
            try {
                OrganizationContext.withOrganization(organizationId, () -> dispatchOf(organizationId));
            } catch (RuntimeException failure) {
                log.warn("No se pudo despachar los sync jobs de {}: {}", organizationId,
                        failure.getMessage());
            }
        }
    }

    /**
     * Reclama y despacha los jobs de una organización. El executor hereda el contexto: el job
     * corre sin request y la sesión Hibernate necesita la organización dueña.
     *
     * @param organizationId organización con trabajo
     */
    private void dispatchOf(UUID organizationId) {
        jobs.failExhausted();
        List<UUID> claimable = jobs.claimable();
        for (UUID id : claimable) {
            if (!jobs.claim(id, workerId)) {
                continue;
            }
            try {
                executor.execute(() -> OrganizationContext.withOrganization(organizationId, () -> run(id)));
            } catch (RuntimeException unavailable) {
                // El pool no acepta el trabajo: vuelve a la cola ya, sin gastar un intento. Si
                // solo se dejara RUNNING, el latido le renovaría el lease para siempre.
                jobs.release(id, workerId);
                log.warn("No se pudo despachar el sync job {}: {}", id, unavailable.getMessage());
            }
        }
    }

    /**
     * Renueva el lease de los jobs que esta instancia está ejecutando.
     */
    @Scheduled(fixedDelayString = "${app.sync.jobs.heartbeat-ms:20000}")
    public void heartbeat() {
        if (!properties.enabled()) {
            return;
        }
        for (UUID organizationId : organizations.withRunningJobs(workerId)) {
            runFor(organizationId, () -> jobs.heartbeat(workerId));
        }
    }

    /** Deletes terminal jobs past their retention. */
    @Scheduled(fixedDelayString = "${app.sync.jobs.cleanup-ms:3600000}")
    public void cleanup() {
        if (!properties.enabled()) {
            return;
        }
        for (UUID organizationId : organizations.withFinishedJobs()) {
            runFor(organizationId, jobs::cleanup);
        }
    }

    /**
     * Runs housekeeping for one organization, isolating its failures from the rest.
     *
     * @param organizationId organization that owns the jobs
     * @param action work executed with its context bound
     */
    private void runFor(UUID organizationId, Runnable action) {
        try {
            OrganizationContext.withOrganization(organizationId, action);
        } catch (RuntimeException failure) {
            log.warn("No se pudo mantener los sync jobs de {}: {}", organizationId,
                    failure.getMessage());
        }
    }

    /**
     * Ejecuta un job reclamado y registra su resultado.
     *
     * @param id job
     */
    void run(UUID id) {
        RoadmapSyncJobEntity job = jobs.load(id);
        if (job == null) {
            return;
        }
        try {
            SyncSummary summary = syncService.sync(job.getCourseCohortId());
            jobs.complete(id, workerId, new RoadmapSyncJobService.SyncJobSummary(summary.created(), summary.renamed(),
                    summary.reordered(), summary.removed(), summary.remote()));
        } catch (ApiException failure) {
            jobs.fail(id, workerId, failure.getMessageKey(), failure.getArgs(), failure.getStatusCode().value());
        } catch (RuntimeException failure) {
            log.error("El sync job {} falló con un error inesperado", id, failure);
            jobs.fail(id, workerId, "sync.jobs-unexpected", new Object[0], INTERNAL_ERROR_STATUS);
        }
    }
}
