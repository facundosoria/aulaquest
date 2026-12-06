package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.common.organization.RoadmapOrganizations;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks.PendingMark;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Dispara la copia a Neo4j de los roadmaps marcados (T-18.3, DEC-021): enseguida
 * después de cada commit, y de respaldo cada pocos segundos para las marcas que
 * quedaron pendientes.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GraphSyncTrigger {

    // Una marca se borra solo si la copia terminó bien y nadie volvió a marcar
    // mientras tanto. Si la copia falla (por ejemplo, Neo4j caído) la marca
    // queda con un intento más y el respaldo la vuelve a probar: la edición
    // del profesor ya está guardada en Postgres y no se pierde.

    /** Copia de un roadmap entero. */
    private final RoadmapProjector projector;

    /** Marcas pendientes. */
    private final GraphSyncMarks marks;

    /** Tamaño de cada pasada. */
    private final GraphSyncProperties properties;

    /** Hilo aparte para no demorar la respuesta al profesor. */
    private final TaskExecutor executor;

    /** Organización persistida de cada roadmap. */
    private final RoadmapOrganizations organizations;

    /** Circuito de disponibilidad de Neo4j. */
    private final GraphAvailability availability;

    /**
     * Crea el disparador asíncrono.
     *
     * @param roadmapProjector proyector completo
     * @param syncMarks marcas pendientes
     * @param syncProperties tamaño de cada pasada
     * @param syncExecutor hilo de las copias inmediatas
     * @param roadmapOrganizations organización persistida de cada roadmap
     * @param graphAvailability circuito de disponibilidad
     */
    public GraphSyncTrigger(RoadmapProjector roadmapProjector, GraphSyncMarks syncMarks,
                            GraphSyncProperties syncProperties,
                            @Qualifier(GraphSyncSchedulingConfig.EXECUTOR) TaskExecutor syncExecutor,
                            RoadmapOrganizations roadmapOrganizations,
                            GraphAvailability graphAvailability) {
        this.projector = roadmapProjector;
        this.marks = syncMarks;
        this.properties = syncProperties;
        this.executor = syncExecutor;
        this.organizations = roadmapOrganizations;
        this.availability = graphAvailability;
    }

    /**
     * Copia enseguida los roadmaps de un commit, en otro hilo.
     *
     * @param changed roadmaps cambiados y ya marcados
     */
    @EventListener
    public void onStructureChanged(GraphStructureChanged changed) {
        if (!availability.isAvailable()) {
            log.debug("Copia inmediata a Neo4j omitida: el circuito está abierto");
            return;
        }
        try {
            executor.execute(() -> changed.roadmapIds().forEach(this::syncNow));
        } catch (TaskRejectedException rejected) {
            // La marca ya está en Postgres; el respaldo la toma más tarde.
            log.debug("Copia inmediata a Neo4j descartada: la cola está llena");
        }
    }

    /**
     * Respaldo: copia las marcas pendientes, las más viejas primero.
     *
     * @return cuántos roadmaps quedaron copiados en esta pasada
     */
    @Scheduled(fixedDelayString = "${app.features.graph-sync.retry-delay-ms:5000}",
            initialDelayString = "${app.features.graph-sync.retry-initial-delay-ms:0}",
            scheduler = GraphSyncSchedulingConfig.SCHEDULER)
    public int retryPending() {
        if (!availability.isAvailable()) {
            return 0;
        }
        int synced = 0;
        for (PendingMark mark : marks.pending(properties.batchSize())) {
            if (sync(mark)) {
                synced++;
            }
        }
        return synced;
    }

    /**
     * Copia un roadmap si tiene una marca pendiente.
     *
     * @param roadmapId roadmap a copiar
     * @return true si lo copió y borró su marca
     */
    public boolean syncNow(UUID roadmapId) {
        return marks.of(roadmapId).map(this::sync).orElse(false);
    }

    /**
     * Copia un roadmap aunque no tenga marca, sin tocar las marcas (T-18.2).
     *
     * @param roadmapId roadmap a copiar
     * @return true si lo copió; false si no está vigente en Postgres
     * @throws ApiException 503 si Neo4j no está disponible
     */
    public synchronized boolean projectNow(UUID roadmapId) {
        // Mismo candado que sync: la reconstrucción no corre a la vez que una
        // copia inmediata o del respaldo del mismo roadmap.
        if (!availability.allowRequest()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "graph.unavailable");
        }
        try {
            boolean projected = organizations.withRoadmapOrganization(roadmapId, () -> projector.project(roadmapId));
            availability.recordSuccess();
            return projected;
        } catch (RuntimeException failure) {
            availability.recordFailure(failure);
            throw failure;
        }
    }

    // Un solo hilo copia a la vez: la copia inmediata y el respaldo pueden
    // tomar el mismo roadmap, y dos copias simultáneas pelearían por los
    // mismos nodos de Neo4j.
    private synchronized boolean sync(PendingMark mark) {
        if (!availability.allowRequest()) {
            return false;
        }
        try {
            organizations.withRoadmapOrganization(mark.roadmapId(), () -> projector.project(mark.roadmapId()));
            availability.recordSuccess();
            return marks.clear(mark);
        } catch (RuntimeException failure) {
            availability.recordFailure(failure);
            log.warn("No se pudo copiar a Neo4j el roadmap {} (intento {})", mark.roadmapId(),
                    mark.attempts() + 1, failure);
            marks.recordFailure(mark.roadmapId(), failure.getMessage());
            return false;
        }
    }
}
