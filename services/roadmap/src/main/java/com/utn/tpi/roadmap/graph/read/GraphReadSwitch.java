package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.resilience.GraphResilienceProperties;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.Neo4jGraphCounter;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Decide, pedido por pedido, si un roadmap se lee de Neo4j (HT-18, T-18.6,
 * DEC-021). Si no se puede, el que llama lee de Postgres como siempre.
 *
 * <p>La lectura corre en un hilo aparte con timeout propio: un Neo4j
 * degradado que no responde deja de colgar la request del usuario aunque el
 * driver no corte la consulta. El circuito sigue evitando tocar Neo4j
 * mientras está caído.</p>
 *
 * <p><strong>El {@code read} corre en ese hilo, no en el de la request.</strong>
 * Tiene que ser autocontenido: sin {@code SecurityContext}, MDC ni una
 * transacción JPA del hilo que llama. Las lecturas del módulo graph son solo
 * Neo4j (contador y loader), así que cumplen esa condición; si alguna vez se
 * pasa una lectura que dependa de esos contextos, hay que capturarlos antes.
 * {@code future.cancel(true)} es solo un intento: la consulta puede seguir en
 * Neo4j hasta que la corten los timeouts del driver.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class GraphReadSwitch {

    // La copia a Neo4j sale en otro hilo después del commit. Mientras el
    // roadmap tiene marca en graph_sync_pending, Neo4j puede estar atrasado:
    // la marca se escribe en la misma transacción que la edición y se borra
    // recién cuando la copia terminó bien (T-18.3). Se consulta antes y
    // después de leer: si aparece durante la lectura, lo leído pudo quedar
    // viejo y se responde desde Postgres. B4 aplica la misma guarda al gate
    // y conserva una foto solo durante su transacción de lectura.

    /** Copias pendientes por roadmap. */
    private final GraphSyncMarks marks;

    /** Si el roadmap está vigente en Neo4j. */
    private final Neo4jGraphCounter counter;

    /** Circuito de disponibilidad de Neo4j. */
    private final GraphAvailability availability;

    /** Timeout de una lectura completa. */
    private final GraphResilienceProperties properties;

    /** Hilos de las lecturas, separados de los hilos HTTP. */
    private final ExecutorService readExecutor = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "graph-read-");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Lee de Neo4j si el roadmap está al día ahí; si no, vacío.
     *
     * @param roadmapId roadmap pedido
     * @param read lectura desde Neo4j
     * @param <T> lo que devuelve la lectura
     * @return la lectura de Neo4j, o vacío para leer de Postgres
     */
    public <T> Optional<T> fromNeo4j(UUID roadmapId, Supplier<T> read) {
        if (marks.of(roadmapId).isPresent()) {
            return Optional.empty();
        }
        if (!availability.allowRequest()) {
            return Optional.empty();
        }
        Future<Optional<T>> future = readExecutor.submit(() -> {
            if (!counter.isActive(roadmapId)) {
                return Optional.empty();
            }
            return Optional.of(read.get());
        });
        try {
            Optional<T> value = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            if (value.isEmpty()) {
                availability.recordSuccess();
                return Optional.empty();
            }
            if (marks.of(roadmapId).isPresent()) {
                availability.recordSuccess();
                log.info("El roadmap {} cambió durante la lectura de Neo4j: se lee de Postgres", roadmapId);
                return Optional.empty();
            }
            availability.recordSuccess();
            return value;
        } catch (TimeoutException timeout) {
            future.cancel(true);
            availability.recordFailure(timeout);
            log.warn("La lectura de Neo4j del roadmap {} superó {}: se lee de Postgres",
                    roadmapId, properties.timeout());
            return Optional.empty();
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            // Neo4j caído no le llega al usuario: Postgres tiene todo.
            availability.recordFailure(cause);
            log.warn("No se pudo leer de Neo4j el roadmap {}: se lee de Postgres", roadmapId, cause);
            return Optional.empty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            availability.recordFailure(interrupted);
            return Optional.empty();
        }
    }

    /** Cierra los hilos de lectura al apagar la aplicación. */
    @PreDestroy
    void shutdown() {
        readExecutor.shutdownNow();
    }
}
