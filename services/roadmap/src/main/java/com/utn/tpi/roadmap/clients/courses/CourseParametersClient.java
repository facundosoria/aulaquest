package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Lee los parámetros efectivos de una cohorte desde Courses.
 * <p>Courses resuelve los overrides de la cohorte sobre los defaults globales.
 * Roadmap no mezcla valores: consume el valor efectivo ya resuelto.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseParametersClient {

    /**
     * Lee los parámetros efectivos de la cohorte.
     * @param courseCohortId cohorte consultada
     * @return valores efectivos de PAR-01, PAR-09, PAR-13 y PAR-20
     * @throws CourseParametersUnavailableException si Courses no responde o el payload es inválido
     */
    EffectiveCourseParameters forCourse(UUID courseCohortId);
}
