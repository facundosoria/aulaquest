package com.utn.tpi.roadmap.graph.sync;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Métricas del backlog de copias a Neo4j: marcas pendientes y antigüedad de la
 * más vieja. Sirven para alertar cuando el grafo quedó atrasado.
 */
@Component
public class GraphSyncMetrics {

    /**
     * Publica las métricas del backlog.
     *
     * @param marks marcas pendientes
     * @param clock reloj de la plataforma
     * @param meters registro de métricas
     */
    public GraphSyncMetrics(GraphSyncMarks marks, Clock clock, MeterRegistry meters) {
        Gauge.builder("graph.sync.pending", marks, GraphSyncMarks::count)
                .description("Roadmaps con cambios pendientes de copiar a Neo4j")
                .register(meters);
        Gauge.builder("graph.sync.oldest.pending.age", marks,
                        pending -> ageSeconds(pending, clock))
                .description("Antigüedad en segundos de la copia pendiente más vieja")
                .register(meters);
    }

    private static double ageSeconds(GraphSyncMarks marks, Clock clock) {
        Instant oldest = marks.oldestMarkedAt().orElse(null);
        return oldest == null ? 0d : Duration.between(oldest, clock.instant()).toSeconds();
    }
}
