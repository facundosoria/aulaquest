package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Doble mutable del material de Courses para los escenarios BDD de HU-46.
 * Devuelve solo los materiales registrados cuya sección se pidió, simula la
 * caída y cuenta las llamadas para verificar que el lote es uno solo.
 */
public final class FixedCoursesMaterialClient implements CoursesMaterialClient {

    /** Materiales que conoce Courses en el escenario. */
    private final List<CourseMaterial> known = new CopyOnWriteArrayList<>();

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Cantidad de llamadas recibidas. */
    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public List<CourseMaterial> materialOf(UUID courseCohortId, Collection<UUID> sectionIds) {
        calls.incrementAndGet();
        if (unavailable.get()) {
            throw new MaterialUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
        return known.stream().filter(m -> sectionIds.contains(m.courseSectionId())).toList();
    }

    @Override
    public List<CourseMaterial> cohortMaterialOf(UUID courseCohortId) {
        calls.incrementAndGet();
        if (unavailable.get()) {
            throw new MaterialUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
        return known.stream().filter(m -> m.courseSectionId() == null).toList();
    }

    /**
     * Registra un material como existente en Courses.
     * @param material material que Courses devolverá para su sección
     */
    public void add(CourseMaterial material) {
        known.add(material);
    }

    /**
     * Simula que Courses no responde.
     * @param down true para que la próxima llamada falle
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /**
     * Cantidad de llamadas al lote de material.
     * @return las llamadas acumuladas
     */
    public int calls() {
        return calls.get();
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        known.clear();
        unavailable.set(false);
        calls.set(0);
    }
}
