package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Rastro local de una cohorte en la organización vinculada. Confirma la
 * visibilidad cuando Courses no responde (#474); nunca contradice a Courses.
 */
@FunctionalInterface
public interface CohortLocalEvidence {

    /** Sin rastro local: la visibilidad depende sólo de Courses. */
    CohortLocalEvidence NONE = courseCohortId -> false;

    /**
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return true si Roadmap ya tiene datos de la cohorte en la organización
     */
    boolean knows(UUID courseCohortId);
}
