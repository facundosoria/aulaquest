package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.common.organization.RoadmapOrganizations;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapDifference;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapFailure;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Reconstruye Neo4j desde Postgres y compara las dos bases (HT-18, T-18.2,
 * DEC-021). La comparación es la misma para el reporte y la reconciliación.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GraphReconciliation {

    // Cada roadmap va por separado: si uno falla (por ejemplo Neo4j caído a
    // mitad de la pasada), se anota en el reporte y se sigue con el resto.
    // Una sola pasada a la vez: dos reconstrucciones (o una y la
    // reconciliación periódica) sólo duplicarían el trabajo y el ruido.

    /** Diferencia de un roadmap dado de baja en Postgres que Neo4j sigue mostrando. */
    static final String STALE_IN_NEO4J = "el roadmap está dado de baja en Postgres y sigue vigente en Neo4j";

    /** Circuito de disponibilidad de Neo4j. */
    private final GraphAvailability availability;

    /** Todos los roadmaps de Postgres. */
    private final RoadmapIds roadmapIds;

    /** Copia con el mismo candado que la copia inmediata y el respaldo (T-18.3). */
    private final GraphSyncTrigger trigger;

    /** Foto de Postgres de un roadmap. */
    private final RoadmapStructureReader reader;

    /** Foto convertida al modelo de Neo4j: de ahí sale lo esperado. */
    private final RoadmapGraphMapper mapper;

    /** Lo vigente en Neo4j. */
    private final Neo4jGraphCounter counter;

    /** Marcas para volver a copiar. */
    private final GraphSyncMarks marks;

    /** Organización persistida de cada roadmap, para recorrerlos sin una request. */
    private final RoadmapOrganizations organizations;

    /** Si hay una pasada en curso. */
    private final AtomicBoolean running = new AtomicBoolean();

    /**
     * Copia todos los roadmaps a Neo4j y compara cada uno al terminar.
     *
     * @return el reporte de la pasada
     * @throws ApiException 503 con Neo4j no disponible o 409 con otra pasada en curso
     */
    public GraphReport rebuildAll() {
        return onePass(() -> reportOf(roadmapIds.all().stream().map(this::rebuildOne).toList(), List.of()));
    }

    /**
     * Compara todos los roadmaps sin copiar y marca los que difieran.
     *
     * @return el reporte, con los roadmaps marcados otra vez
     * @throws ApiException 503 con Neo4j no disponible o 409 con otra pasada en curso
     */
    public GraphReport reconcile() {
        return onePass(() -> {
            List<Outcome> outcomes = roadmapIds.all().stream().map(this::reconcileOne).toList();
            List<UUID> toMark = outcomes.stream().filter(Outcome::differs).map(Outcome::roadmapId).toList();
            if (!toMark.isEmpty()) {
                toMark.forEach(id -> organizations.withRoadmapOrganization(id, () -> {
                    marks.mark(List.of(id));
                    return null;
                }));
            }
            return reportOf(outcomes, toMark);
        });
    }

    private GraphReport onePass(Supplier<GraphReport> pass) {
        if (!availability.isAvailable()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "graph.unavailable");
        }
        if (!running.compareAndSet(false, true)) {
            throw new ApiException(HttpStatus.CONFLICT, "graph.pass-running");
        }
        try {
            return pass.get();
        } finally {
            running.set(false);
        }
    }

    private Outcome rebuildOne(UUID roadmapId) {
        return guarded(roadmapId, id -> trigger.projectNow(id) ? compareOne(id) : Outcome.removed(id, false));
    }

    // Un roadmap dado de baja sólo en Postgres (por ejemplo con un UPDATE
    // nativo) no deja marca: si Neo4j lo sigue mostrando, se marca para que
    // la copia le ponga la baja lógica.
    private Outcome reconcileOne(UUID roadmapId) {
        return guarded(roadmapId, id -> reader.read(id)
                .map(snapshot -> compareOne(id, snapshot))
                .orElseGet(() -> Outcome.removed(id, counter.isActive(id))));
    }

    private Outcome compareOne(UUID roadmapId) {
        return reader.read(roadmapId)
                .map(snapshot -> compareOne(roadmapId, snapshot))
                .orElseGet(() -> Outcome.removed(roadmapId, false));
    }

    private Outcome compareOne(UUID roadmapId, RoadmapSnapshot snapshot) {
        return Outcome.compared(new RoadmapComparison(roadmapId,
                GraphCounts.expected(mapper.map(snapshot)), counter.actual(roadmapId)));
    }

    private Outcome guarded(UUID roadmapId, Function<UUID, Outcome> step) {
        try {
            return organizations.withRoadmapOrganization(roadmapId, () -> step.apply(roadmapId));
        } catch (RuntimeException failure) {
            // El detalle (host, Cypher) queda en el log; el reporte sólo
            // dice qué tipo de falla fue.
            log.warn("No se pudo reconstruir o comparar el roadmap {} en Neo4j", roadmapId, failure);
            return Outcome.failure(roadmapId, failure.getClass().getSimpleName());
        }
    }

    private static GraphReport reportOf(List<Outcome> outcomes, List<UUID> markedAgain) {
        List<RoadmapComparison> compared = outcomes.stream().map(Outcome::comparison)
                .filter(Objects::nonNull).toList();
        List<RoadmapDifference> different = outcomes.stream().filter(Outcome::differs)
                .map(outcome -> new RoadmapDifference(outcome.roadmapId(), outcome.differences()))
                .toList();
        return new GraphReport(compared.size(),
                (int) compared.stream().filter(RoadmapComparison::matches).count(),
                different,
                outcomes.stream().filter(Outcome::removed).map(Outcome::roadmapId).toList(),
                outcomes.stream().filter(outcome -> outcome.error() != null)
                        .map(outcome -> new RoadmapFailure(outcome.roadmapId(), outcome.error()))
                        .toList(),
                markedAgain);
    }

    // Qué pasó con un roadmap en la pasada: la comparación si se pudo
    // comparar, si está dado de baja en Postgres, si aun así Neo4j lo sigue
    // mostrando vigente y el tipo de falla si falló.
    private record Outcome(UUID roadmapId, RoadmapComparison comparison, boolean removed, boolean staleInNeo4j,
                           String error) {

        static Outcome compared(RoadmapComparison comparison) {
            return new Outcome(comparison.roadmapId(), comparison, false, false, null);
        }

        static Outcome removed(UUID roadmapId, boolean staleInNeo4j) {
            return new Outcome(roadmapId, null, true, staleInNeo4j, null);
        }

        static Outcome failure(UUID roadmapId, String error) {
            return new Outcome(roadmapId, null, false, false, error);
        }

        boolean differs() {
            return staleInNeo4j || comparison != null && !comparison.matches();
        }

        List<String> differences() {
            return staleInNeo4j ? List.of(STALE_IN_NEO4J) : comparison.differences();
        }
    }
}
