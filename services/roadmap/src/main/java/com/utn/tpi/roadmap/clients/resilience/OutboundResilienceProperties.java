package com.utn.tpi.roadmap.clients.resilience;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración común de los breakers y del reintento de los clientes salientes.
 * Los valores por defecto son un punto de partida, sin mediciones de producción.
 * @param windowSize llamadas recientes que evalúa cada breaker
 * @param minimumCalls llamadas mínimas antes de calcular el porcentaje de fallos
 * @param failureRateThreshold porcentaje de fallos que abre el circuito
 * @param openWait tiempo con el circuito abierto antes de probar de nuevo
 * @param halfOpenCalls llamadas de prueba para decidir si el destino se recuperó
 * @param retryDelay espera base antes del único reintento
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.resilience")
public record OutboundResilienceProperties(
        @Positive @DefaultValue("20") int windowSize,
        @Positive @DefaultValue("10") int minimumCalls,
        @Positive @Max(OutboundResilienceProperties.MAX_PERCENT) @DefaultValue("50") int failureRateThreshold,
        @NotNull @DefaultValue("30s") Duration openWait,
        @Positive @DefaultValue("3") int halfOpenCalls,
        @NotNull @DefaultValue("100ms") Duration retryDelay) {

    /** Tope de un porcentaje de fallos. */
    public static final int MAX_PERCENT = 100;
}
