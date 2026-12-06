package com.utn.tpi.roadmap.clients.resilience;

import com.utn.tpi.roadmap.clients.ClientHttpTimeouts;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Protege los clientes salientes con un breaker por destino y un reintento.
 * Con el circuito abierto se responde en el momento, en vez de esperar el timeout
 * en cada request. El breaker va por fuera del reintento: un pedido reintentado
 * cuenta como una sola llamada.
 */
@Component
public class OutboundResilience {

    /** Breakers por destino. */
    private final CircuitBreakerRegistry breakers;

    /** Interceptor compartido: no guarda estado por pedido. */
    private final RetryInterceptor retry;

    /**
     * Crea un breaker por destino y publica sus métricas.
     * @param properties configuración común
     * @param meters registro de métricas
     */
    public OutboundResilience(OutboundResilienceProperties properties, MeterRegistry meters) {
        this.breakers = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(properties.windowSize())
                .minimumNumberOfCalls(properties.minimumCalls())
                .failureRateThreshold(properties.failureRateThreshold())
                .waitDurationInOpenState(properties.openWait())
                .permittedNumberOfCallsInHalfOpenState(properties.halfOpenCalls())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .build());
        for (OutboundDestination destination : OutboundDestination.values()) {
            breakers.circuitBreaker(destination.breakerName());
        }
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(breakers).bindTo(meters);
        this.retry = new RetryInterceptor(properties.retryDelay());
    }

    /**
     * Prepara el builder de un cliente saliente con su timeout y su protección.
     * @param builder builder compartido; se clona para no afectar a otros clientes
     * @param readTimeout espera máxima de la respuesta
     * @param destination servicio al que llama el cliente
     * @return builder propio del cliente
     */
    public RestClient.Builder client(RestClient.Builder builder, Duration readTimeout,
                                     OutboundDestination destination) {
        return protect(builder.clone().requestFactory(ClientHttpTimeouts.requestFactory(readTimeout)), destination);
    }

    /**
     * Agrega la protección del destino al final de los interceptores del builder.
     * @param builder builder ya clonado para este cliente
     * @param destination servicio al que llama el cliente
     * @return el mismo builder
     */
    public RestClient.Builder protect(RestClient.Builder builder, OutboundDestination destination) {
        return builder
                .requestInterceptor(new CircuitBreakerInterceptor(breaker(destination)))
                .requestInterceptor(retry);
    }

    /**
     * Breaker de un destino.
     * @param destination servicio de destino
     * @return su breaker
     */
    CircuitBreaker breaker(OutboundDestination destination) {
        return breakers.circuitBreaker(destination.breakerName());
    }
}
