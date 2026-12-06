package com.utn.tpi.roadmap.graph.resilience;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Circuito de disponibilidad de Neo4j. Evita esperar el timeout del driver en
 * cada request cuando el grafo está caído o degradado.
 *
 * <p>El estado es por instancia: cada réplica aprende por su cuenta. Las marcas
 * de {@code graph_sync_pending} siguen siendo la fuente durable de trabajo.</p>
 */
@Slf4j
@Component
public class GraphAvailability {

    /** Estado del circuito. */
    public enum State {
        /** Neo4j responde o todavía no superó el umbral. */
        CLOSED,
        /** Neo4j no responde; se salta el acceso. */
        OPEN,
        /** Se permite una prueba para decidir si vuelve a cerrar. */
        HALF_OPEN
    }

    /** Configuración del circuito. */
    private final GraphResilienceProperties properties;

    /** Reloj de la plataforma. */
    private final Clock clock;

    /** Estado actual. */
    private State currentState = State.CLOSED;

    /** Fallos consecutivos de disponibilidad. */
    private int consecutiveFailures;

    /** Momento en que se puede probar de nuevo. */
    private Instant retryAfter = Instant.MIN;

    /** Pruebas restantes en half-open. */
    private int halfOpenRemaining;

    /**
     * Crea el circuito y publica sus métricas.
     *
     * @param resilienceProperties umbral, tiempo abierto y pruebas
     * @param platformClock reloj de la plataforma
     * @param meters registro de métricas
     */
    public GraphAvailability(GraphResilienceProperties resilienceProperties, Clock platformClock,
                             MeterRegistry meters) {
        this.properties = resilienceProperties;
        this.clock = platformClock;
        Gauge.builder("graph.circuit.open", this, availability -> availability.isAvailable() ? 0 : 1)
                .description("1 cuando el circuito de Neo4j está abierto")
                .register(meters);
        Gauge.builder("graph.circuit.failures", this, GraphAvailability::failures)
                .description("Fallos consecutivos de disponibilidad de Neo4j")
                .register(meters);
    }

    /**
     * Pide permiso para tocar Neo4j.
     *
     * @return true si se puede intentar; false si el circuito está abierto
     */
    public synchronized boolean allowRequest() {
        Instant now = clock.instant();
        if (currentState == State.OPEN) {
            if (now.isBefore(retryAfter)) {
                return false;
            }
            currentState = State.HALF_OPEN;
            halfOpenRemaining = properties.halfOpenCalls();
            log.info("Circuito de Neo4j en half-open: se habilita una prueba");
        }
        if (currentState == State.HALF_OPEN) {
            if (halfOpenRemaining <= 0) {
                return false;
            }
            halfOpenRemaining--;
        }
        return true;
    }

    /**
     * Registra que Neo4j respondió correctamente.
     */
    public synchronized void recordSuccess() {
        if (currentState != State.CLOSED) {
            log.info("Circuito de Neo4j cerrado: el grafo volvió a responder");
        }
        currentState = State.CLOSED;
        consecutiveFailures = 0;
        retryAfter = Instant.MIN;
        halfOpenRemaining = 0;
    }

    /**
     * Registra una falla. Solo las fallas de disponibilidad cuentan para abrir
     * el circuito; un error de datos de un roadmap no bloquea al resto.
     *
     * @param failure error original
     */
    public synchronized void recordFailure(Throwable failure) {
        if (!GraphFailures.isUnavailable(failure)) {
            if (currentState == State.HALF_OPEN) {
                recordSuccess();
            }
            return;
        }
        consecutiveFailures++;
        if (currentState == State.HALF_OPEN || consecutiveFailures >= properties.failureThreshold()) {
            currentState = State.OPEN;
            retryAfter = clock.instant().plus(properties.openDuration());
            halfOpenRemaining = 0;
            log.warn("Circuito de Neo4j abierto por {} fallos; se reintenta después de {}",
                    consecutiveFailures, properties.openDuration());
        }
    }

    /**
     * Indica si Neo4j se puede usar ahora.
     *
     * @return false solo con el circuito abierto
     */
    public synchronized boolean isAvailable() {
        // Con el cooldown terminado, el próximo acceso debe llamar a
        // allowRequest() para pasar a HALF_OPEN y consumir la prueba.
        return currentState != State.OPEN || !clock.instant().isBefore(retryAfter);
    }

    /**
     * Indica si el circuito está abierto, aunque el cooldown haya terminado.
     *
     * @return true mientras no se haya probado la recuperación
     */
    public synchronized boolean isOpen() {
        return currentState == State.OPEN;
    }

    /**
     * @return nombre del estado actual
     */
    public synchronized String state() {
        return currentState.name();
    }

    /**
     * @return fallos consecutivos de disponibilidad
     */
    public synchronized int failures() {
        return consecutiveFailures;
    }

    /**
     * @return momento en que se reintenta, o {@link Instant#MIN} si está cerrado
     */
    public synchronized Instant openUntil() {
        return retryAfter;
    }
}
