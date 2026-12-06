package com.utn.tpi.roadmap.clients.courses;

import java.util.Set;
import java.util.UUID;

/** Cohortes activas de un docente en Courses (F-05). */
public interface CourseCohortsClient {

    /**
     * Cohortes activas donde el docente tiene asignación vigente.
     * @param professorId docente consultado
     * @return identificadores de cohorte, sin duplicados
     * @throws CohortsUnavailableException si Courses no responde o rechaza el token
     */
    Set<UUID> activeCohortIds(UUID professorId);
}
