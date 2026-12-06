package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.ProgressScope;

import java.util.UUID;

/**
 * Contra qué XP se mide el nivel o el ranking (HT-17, T-17.3): el del curso
 * ({@code total_xp}, que suma los roadmaps en modo COURSE) o el propio de un
 * roadmap en modo ROADMAP (lo ganado mientras estaba en ese modo). Un
 * roadmap COURSE tiene el ámbito de su curso.
 * @param courseCohortId curso: contra él se autoriza y se toman los alumnos
 * @param ownRoadmapId roadmap en modo ROADMAP; null para el ámbito del curso
 */
public record XpScope(UUID courseCohortId, UUID ownRoadmapId) {

    /**
     * Ámbito del curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el ámbito
     */
    public static XpScope ofCourse(UUID courseCohortId) {
        return new XpScope(courseCohortId, null);
    }

    /**
     * Ámbito de la ruta: por curso mide el curso; por roadmap, el del roadmap
     * según el modo elegido para su XP.
     * @param ref roadmap que resolvió la ruta
     * @param roadmap el mismo roadmap, ya leído
     * @return el ámbito
     */
    public static XpScope of(RoadmapRef ref, RoadmapEntity roadmap) {
        if (!ref.byRoadmap() || roadmap.getProgressScope() != ProgressScope.ROADMAP) {
            return ofCourse(ref.courseCohortId());
        }
        return new XpScope(roadmap.getCourseCohortId(), roadmap.getId());
    }

    /**
     * Si es el ámbito del curso.
     * @return true si el XP es {@code total_xp}
     */
    public boolean isCourse() {
        return ownRoadmapId == null;
    }
}
