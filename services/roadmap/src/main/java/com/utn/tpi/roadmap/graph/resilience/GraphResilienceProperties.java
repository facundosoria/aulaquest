package com.utn.tpi.roadmap.graph.resilience;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Protección del acceso a Neo4j: umbral de fallos, tiempo abierto, pruebas
 * permitidas en half-open y timeout de una lectura. Son parámetros de
 * resiliencia, no feature flags.
 *
 * @param failureThreshold fallos consecutivos que abren el circuito
 * @param openDuration tiempo que el circuito queda abierto antes de probar
 * @param halfOpenCalls llamadas permitidas durante la prueba half-open
 * @param timeout tiempo máximo de una lectura completa (estado + datos)
 */
@Validated
@ConfigurationProperties(prefix = "app.graph.resilience")
@SuppressWarnings("PMD.CommentSize")
public record GraphResilienceProperties(
        @DefaultValue("3") @Min(1) int failureThreshold,
        @NotNull @DefaultValue("30s") Duration openDuration,
        @DefaultValue("1") @Min(1) int halfOpenCalls,
        @NotNull @DefaultValue("1s") Duration timeout) {

    /**
     * Rechaza duraciones inválidas al arrancar.
     *
     * @throws IllegalArgumentException si {@code openDuration} o {@code timeout} no son positivas
     */
    public GraphResilienceProperties {
        if (openDuration != null && openDuration.isNegative()) {
            throw new IllegalArgumentException("app.graph.resilience.open-duration no puede ser negativa");
        }
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("app.graph.resilience.timeout debe ser positiva");
        }
    }
}
