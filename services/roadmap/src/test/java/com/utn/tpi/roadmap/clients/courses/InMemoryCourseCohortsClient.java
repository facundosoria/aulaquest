package com.utn.tpi.roadmap.clients.courses;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Doble en memoria de las cohortes asignadas a un docente (F-05). Vive en
 * {@code src/test} y solo se publica con {@code app.clients.course-cohorts.mode=stub}.
 */
public final class InMemoryCourseCohortsClient implements CourseCohortsClient {

    /** Cohortes activas de cada docente. */
    private final Map<UUID, Set<UUID>> cohorts = new ConcurrentHashMap<>();

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    @Override
    public Set<UUID> activeCohortIds(UUID professorId) {
        failIfUnavailable();
        return Set.copyOf(cohorts.getOrDefault(professorId, Set.of()));
    }

    /**
     * Fija las cohortes activas que Courses devolverá para el docente.
     * @param professorId docente consultado
     * @param cohortIds cohortes asignadas
     */
    public void setCohorts(UUID professorId, Set<UUID> cohortIds) {
        cohorts.put(professorId, Set.copyOf(cohortIds));
    }

    /**
     * Simula que Courses no responde.
     * @param down true para que la próxima llamada falle
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        cohorts.clear();
        unavailable.set(false);
    }

    private void failIfUnavailable() {
        if (unavailable.compareAndSet(true, false)) {
            throw new CohortsUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
    }
}
