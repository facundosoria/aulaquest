package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.courses.CatalogUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Doble mutable de las secciones de Courses para los escenarios BDD de
 * sincronización (HU-36). Permite fijar la respuesta, simular la caída y
 * contar cuántas llamadas hizo el servicio sin conocer HTTP.
 */
public final class FixedCourseSectionsClient implements CourseSectionsClient {

    /** Secciones que devuelve el doble. */
    private final AtomicReference<List<CourseSection>> sections = new AtomicReference<>(List.of());

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Cantidad de llamadas recibidas. */
    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public List<CourseSection> sectionsOf(UUID courseCohortId) {
        calls.incrementAndGet();
        if (unavailable.get()) {
            throw new CatalogUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
        return sections.get();
    }

    /**
     * Fija las secciones que devuelve Courses.
     * @param sections secciones activas, en orden
     */
    public void setSections(List<CourseSection> sections) {
        this.sections.set(List.copyOf(sections));
    }

    /**
     * Simula que Courses no responde.
     * @param unavailable true para que la próxima llamada falle
     */
    public void setUnavailable(boolean unavailable) {
        this.unavailable.set(unavailable);
    }

    /**
     * Cantidad de llamadas al listado de secciones.
     * @return las llamadas acumuladas
     */
    public int calls() {
        return calls.get();
    }
}
