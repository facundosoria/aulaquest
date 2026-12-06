package com.utn.tpi.roadmap.common.health;

import com.netflix.appinfo.InstanceInfo.InstanceStatus;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.StatusAggregator;
import org.springframework.cloud.netflix.eureka.EurekaHealthCheckHandler;

/**
 * Publica en Eureka el estado del grupo {@code readiness} en vez del health
 * general. El grafo y el outbox se monitorean aparte: si Neo4j está lento la
 * aplicación sigue sirviendo desde Postgres y no debe salir del ruteo.
 */
public final class ReadinessEurekaHealthCheckHandler extends EurekaHealthCheckHandler {

    /** Endpoint del que se lee el grupo de readiness. */
    private final HealthEndpoint healthEndpoint;

    /**
     * Crea el handler.
     *
     * @param endpoint endpoint de salud
     * @param statusAggregator agregador que exige la clase base
     */
    public ReadinessEurekaHealthCheckHandler(HealthEndpoint endpoint, StatusAggregator statusAggregator) {
        super(statusAggregator);
        this.healthEndpoint = endpoint;
    }

    @Override
    protected InstanceStatus getHealthStatus() {
        return mapToInstanceStatus(healthEndpoint.healthForPath("readiness").getStatus());
    }
}
