package com.utn.tpi.roadmap.clients.courses;

import java.util.List;
import java.util.UUID;

/**
 * Lectura de las secciones de una cohorte en Courses
 * ({@code GET /api/course/course-cohorts/{courseCohortId}/sections}).
 */
public interface CourseSectionsClient {

    /**
     * Secciones activas de la cohorte, raíces y subsecciones, cada una con su padre.
     * Vacío = Courses respondió y la cohorte no tiene secciones.
     * Cohorte inexistente en Courses = 404, nunca indisponibilidad.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return las secciones
     * @throws CatalogUnavailableException si Courses no responde o rechaza la llamada
     */
    List<CourseSection> sectionsOf(UUID courseCohortId);
}
