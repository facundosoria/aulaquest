package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Reconciliación periódica de Neo4j con Postgres (HT-18, T-18.2): encuentra lo
 * que la marca de cada edición no ve (por ejemplo un UPDATE nativo) y lo marca.
 */
@Slf4j
@Component
public class GraphReconcileSchedule {

    // Arranca recién después del primer intervalo: comparar todos los roadmaps
    // al levantar la app demoraría el arranque sin necesidad. Usa el mismo
    // planificador que el respaldo de las copias (T-18.3). Si un ADMIN está
    // corriendo una pasada a mano, este turno se saltea: la del ADMIN ya compara.

    /** Circuito de disponibilidad de Neo4j. */
    private final GraphAvailability availability;

    /** Comparación y marca de los roadmaps desfasados. */
    private final GraphReconciliation reconciliation;

    /**
     * Crea la reconciliación programada.
     *
     * @param graphAvailability circuito de disponibilidad
     * @param graphReconciliation comparación de las dos bases
     */
    public GraphReconcileSchedule(GraphAvailability graphAvailability,
                                  GraphReconciliation graphReconciliation) {
        this.availability = graphAvailability;
        this.reconciliation = graphReconciliation;
    }

    /**
     * Compara las dos bases y marca lo que difiera, con Neo4j disponible.
     *
     * @return el reporte, o vacío con Neo4j no disponible o con otra pasada en curso
     */
    @Scheduled(fixedDelayString = "${app.features.graph-sync.reconcile-delay-ms:3600000}",
            initialDelayString = "${app.features.graph-sync.reconcile-delay-ms:3600000}",
            scheduler = GraphSyncSchedulingConfig.SCHEDULER)
    public Optional<GraphReport> reconcilePeriodically() {
        if (!availability.isAvailable()) {
            log.debug("Reconciliación de Neo4j omitida: el circuito está abierto");
            return Optional.empty();
        }
        GraphReport report;
        try {
            report = reconciliation.reconcile();
        } catch (ApiException busy) {
            if (!"graph.pass-running".equals(busy.getMessageKey())
                    && !"graph.unavailable".equals(busy.getMessageKey())) {
                throw busy;
            }
            log.info("Reconciliación de Neo4j salteada: {}", busy.getMessageKey());
            return Optional.empty();
        }
        if (!report.markedAgain().isEmpty() || !report.failures().isEmpty()) {
            log.warn("Reconciliación de Neo4j: {} roadmaps marcados otra vez y {} que no se pudieron comparar",
                    report.markedAgain().size(), report.failures().size());
        }
        return Optional.of(report);
    }
}
