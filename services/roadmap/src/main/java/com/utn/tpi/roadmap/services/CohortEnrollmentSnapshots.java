package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsProperties;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * Foto corta de las matrículas validadas de una cohorte. Cada usuario sin
 * matrícula local dispara una lectura completa de Courses: sin esta foto, un
 * profesor que abre una pantalla de alumno o varios pedidos simultáneos
 * repetirían todo el recorrido de páginas.
 *
 * <p>Una lectura en curso se comparte y una foto vigente se reutiliza, también
 * cuando salió vacía. Una falla nunca se guarda, porque indisponibilidad no es
 * "cohorte sin alumnos". La clave incluye la organización: la lectura corre con
 * la de quien la pidió y su resultado no puede cruzar organizaciones. El costo
 * es que una matrícula nueva sin evento puede tardar hasta la vigencia de la
 * foto en reconocerse.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
class CohortEnrollmentSnapshots {

    /** Lecturas en curso y fotos vigentes; las fallidas salen solas de la caché. */
    private final AsyncCache<SnapshotKey, Set<UUID>> snapshots;

    /**
     * Crea la foto con la vigencia configurada.
     * @param properties configuración del lote de participantes
     */
    @Autowired
    CohortEnrollmentSnapshots(CourseParticipantsProperties properties) {
        this(properties.snapshotTtl(), Ticker.systemTicker());
    }

    /**
     * Crea la foto con un reloj explícito.
     * @param ttl vigencia de cada foto
     * @param ticker reloj de la caché
     */
    CohortEnrollmentSnapshots(Duration ttl, Ticker ticker) {
        this.snapshots = Caffeine.newBuilder().expireAfterWrite(ttl).ticker(ticker).buildAsync();
    }

    /**
     * Devuelve la foto vigente, espera la lectura en curso o lee en este hilo.
     * Se lee acá y no en el ejecutor de la caché porque la lectura necesita el
     * contexto de organización del pedido.
     * @param courseCohortId cohorte consultada
     * @param reader lectura de Courses, con sus efectos
     * @return los alumnos con matrícula validada
     * @throws RuntimeException la misma falla de la lectura, también a quien la esperaba
     */
    Set<UUID> load(UUID courseCohortId, Supplier<Set<UUID>> reader) {
        SnapshotKey key = new SnapshotKey(OrganizationContext.current().orElse(null), courseCohortId);
        CompletableFuture<Set<UUID>> own = new CompletableFuture<>();
        CompletableFuture<Set<UUID>> running = snapshots.asMap().putIfAbsent(key, own);
        if (running != null) {
            return await(running);
        }
        try {
            Set<UUID> studentIds = reader.get();
            own.complete(studentIds);
            return studentIds;
        } catch (RuntimeException e) {
            own.completeExceptionally(e);
            throw e;
        } finally {
            // Un Error no pasa por el catch: nadie puede quedar esperando esta lectura.
            own.cancel(false);
        }
    }

    // La falla original es del líder y conserva su traza: quien espera la relanza tal cual.
    @SuppressWarnings("PMD.PreserveStackTrace")
    private static Set<UUID> await(CompletableFuture<Set<UUID>> running) {
        try {
            return running.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            throw e;
        }
    }

    /**
     * Clave de una foto.
     * @param organizationId organización del pedido; nula sin multi-organización
     * @param courseCohortId cohorte consultada
     */
    private record SnapshotKey(UUID organizationId, UUID courseCohortId) {
    }
}
