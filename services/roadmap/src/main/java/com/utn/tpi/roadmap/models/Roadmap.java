package com.utn.tpi.roadmap.models;

import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Roadmap de un curso con sus secciones en orden (RF-CUR-01/06).
 */
@Value
@Builder
public class Roadmap {

    /** Identificador. */
    private UUID id;

    /** Cohorte (Courses, courseCohortId). XP y recompensas valen solo acá (RF-REC-01). */
    private UUID courseCohortId;

    /** Curso archivado: solo lectura (RF-CUR-09). */
    private boolean archived;

    /** A dónde suma el XP ganado en el roadmap (T-17.3). */
    @Builder.Default
    private ProgressScope progressScope = ProgressScope.COURSE;

    /** Criterio de orden del ranking (T-45.11). */
    @Builder.Default
    private RankingOrder rankingOrder = RankingOrder.XP;

    /** Secciones en orden de desbloqueo. */
    private List<Section> sections;

    /**
     * Si el XP ganado acá suma al total del curso ({@code total_xp}).
     * @return true en modo COURSE
     */
    public boolean addsToCourseXp() {
        return progressScope != ProgressScope.ROADMAP;
    }

    /**
     * Sección que contiene un nodo que cumple el criterio.
     * @param criteria condición sobre el nodo
     * @return la sección, si hay
     */
    public Optional<Section> sectionContaining(Predicate<Node> criteria) {
        return sections.stream().filter(s -> s.findNode(criteria).isPresent()).findFirst();
    }
}
