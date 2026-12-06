package com.utn.tpi.roadmap.common.health;

import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Sonda del grafo: estado del circuito de Neo4j y backlog de copias. No se
 * incluye en readiness para que la aplicación siga sirviendo desde Postgres
 * mientras el grafo está caído o degradado.
 */
@Component
public class GraphHealthIndicator implements HealthIndicator {

    /** Estado del circuito. */
    private final GraphAvailability availability;

    /** Marcas pendientes de copiar. */
    private final GraphSyncMarks marks;

    /** Reloj de la plataforma. */
    private final Clock clock;

    /**
     * Crea la sonda.
     *
     * @param graphAvailability estado del circuito
     * @param graphSyncMarks marcas pendientes
     * @param platformClock reloj de la plataforma
     */
    public GraphHealthIndicator(GraphAvailability graphAvailability, GraphSyncMarks graphSyncMarks,
                                Clock platformClock) {
        this.availability = graphAvailability;
        this.marks = graphSyncMarks;
        this.clock = platformClock;
    }

    /**
     * Evalúa el estado del grafo.
     *
     * @return {@code UP} si el circuito no está abierto; {@code OUT_OF_SERVICE}
     *         si Neo4j no responde
     */
    @Override
    public Health health() {
        Instant oldest = marks.oldestMarkedAt().orElse(null);
        long oldestAge = oldest == null ? 0L : Duration.between(oldest, clock.instant()).toSeconds();
        Health.Builder builder = availability.isOpen()
                ? Health.status(Status.OUT_OF_SERVICE)
                : Health.up();
        builder.withDetail("circuit", availability.state())
                .withDetail("consecutiveFailures", availability.failures())
                .withDetail("pending", marks.count())
                .withDetail("oldestPendingAgeSeconds", oldestAge);
        if (availability.isOpen()) {
            builder.withDetail("openUntil", availability.openUntil().toString());
        }
        return builder.build();
    }
}
