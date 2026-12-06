package com.utn.tpi.roadmap.clients.courses;

import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/**
 * Doble pendiente: Courses todavía no acepta un token de servicio en el
 * listado de secciones (solo GESTOR/PROFESSOR/STUDENT). Señala
 * indisponibilidad: el consumidor falla sin escribir (T-09.4, sin unidades estándar).
 */
@NoArgsConstructor
public final class PendingCourseSectionsClient implements CourseSectionsClient {

    @Override
    public List<CourseSection> sectionsOf(UUID courseCohortId) {
        throw new CatalogUnavailableException(
                new IllegalStateException("Sin acta con Courses para leer secciones con token de servicio"));
    }
}
