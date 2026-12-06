package com.utn.tpi.roadmap.common.health;

import com.netflix.appinfo.HealthCheckHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.StatusAggregator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Reemplaza el handler de Eureka para que publique readiness. El agregado
 * general incluye {@code graph-status}; un Neo4j lento dejaría al micro fuera
 * del Gateway aunque Postgres siga respondiendo.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "eureka.client.enabled", havingValue = "true", matchIfMissing = true)
public class EurekaReadinessConfig {

    /**
     * Handler de Eureka basado en readiness.
     *
     * @param healthEndpoint endpoint de salud
     * @param statusAggregator agregador que exige la clase base
     * @return el handler
     */
    @Bean
    @Primary
    @ConditionalOnProperty(name = "eureka.client.healthcheck.enabled", havingValue = "true")
    public HealthCheckHandler readinessHealthCheckHandler(HealthEndpoint healthEndpoint,
                                                          StatusAggregator statusAggregator) {
        return new ReadinessEurekaHealthCheckHandler(healthEndpoint, statusAggregator);
    }
}
