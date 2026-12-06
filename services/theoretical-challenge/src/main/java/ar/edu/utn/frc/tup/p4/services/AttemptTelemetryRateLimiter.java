package ar.edu.utn.frc.tup.p4.services;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * HU113: limita a treinta lotes por minuto por intento en la instancia del servicio.
 *
 * <p>El conteo vive en memoria de cada instancia: con una sola réplica es exacto; con varias, cada una
 * cuenta lo suyo y el límite efectivo se multiplica. Las ventanas vacías se liberan, así que el mapa solo
 * guarda los intentos que mandaron lotes en el último minuto.</p>
 */
@Component
public class AttemptTelemetryRateLimiter {
    /** Máximo de lotes admitidos por intento durante la ventana. */
    private static final int MAX_BATCHES_PER_MINUTE = 30;
    /** Duración de la ventana de limitación. */
    private static final long WINDOW_SECONDS = 60L;
    /** Ventanas de conteo independientes por intento. */
    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();
    /** Último barrido de ventanas vencidas; se barre a lo sumo una vez por ventana. */
    private final AtomicReference<Instant> lastSweep;
    /** Reloj inyectado para calcular la ventana y el Retry-After. */
    private final Clock clock;

    /**
     * Crea el limitador con el reloj común de la aplicación.
     * @param appClock reloj UTC compartido
     */
    public AttemptTelemetryRateLimiter(final Clock appClock) {
        this.clock = appClock;
        this.lastSweep = new AtomicReference<>(appClock.instant());
    }

    /**
     * Registra el lote o responde 429 con los segundos restantes en Retry-After.
     * @param attemptId intento que recibe el lote
     */
    public void acquire(final UUID attemptId) {
        final Instant now = clock.instant();
        final Instant cutoff = now.minusSeconds(WINDOW_SECONDS);
        final long[] retrySeconds = {0L};
        // compute serializa por intento: el conteo, el alta y la baja de su ventana no se pisan.
        windows.compute(attemptId, (ignored, current) -> {
            final Window window = current == null ? new Window() : current;
            window.expire(cutoff);
            if (window.timestamps.size() >= MAX_BATCHES_PER_MINUTE) {
                retrySeconds[0] = Math.max(1L,
                        WINDOW_SECONDS - Duration.between(window.timestamps.peekFirst(), now).getSeconds());
            } else {
                window.timestamps.addLast(now);
            }
            return window;
        });
        sweep(now, cutoff);
        if (retrySeconds[0] > 0) {
            throw new RateLimitedException(retrySeconds[0]);
        }
    }

    /**
     * Cantidad de intentos con ventana abierta; sirve para comprobar que el mapa no crece sin límite.
     * @return intentos con lotes en el último minuto, o todavía no barridos
     */
    public int trackedAttempts() {
        return windows.size();
    }

    private void sweep(final Instant now, final Instant cutoff) {
        final Instant previous = lastSweep.get();
        if (previous.isAfter(cutoff) || !lastSweep.compareAndSet(previous, now)) {
            return;
        }
        for (final UUID attemptId : windows.keySet()) {
            windows.computeIfPresent(attemptId, (ignored, window) -> {
                window.expire(cutoff);
                return window.timestamps.isEmpty() ? null : window;
            });
        }
    }

    /** Mantiene los lotes recientes de un intento para una ventana móvil. */
    private static final class Window {
        /** Instantes de llegada que permanecen dentro de la ventana móvil. */
        private final Deque<Instant> timestamps = new ArrayDeque<>();

        private void expire(final Instant cutoff) {
            while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
                timestamps.removeFirst();
            }
        }
    }

    /** Error 429 que conserva el contrato Retry-After del handler común. */
    private static final class RateLimitedException extends ResponseStatusException {
        /** Identificador requerido para la serialización de excepciones. */
        private static final long serialVersionUID = 1L;
        /** Headers que publica el error 429. */
        private final HttpHeaders responseHeaders = new HttpHeaders();

        /**
         * Construye el error con el tiempo restante de espera.
         * @param retrySeconds segundos que faltan para salir de la ventana
         */
        private RateLimitedException(final long retrySeconds) {
            super(HttpStatus.TOO_MANY_REQUESTS, "se superó el límite de lotes de telemetría");
            responseHeaders.set(HttpHeaders.RETRY_AFTER, Long.toString(retrySeconds));
        }

        /** @return headers de la respuesta 429 */
        @Override
        public HttpHeaders getHeaders() {
            return responseHeaders;
        }
    }
}
