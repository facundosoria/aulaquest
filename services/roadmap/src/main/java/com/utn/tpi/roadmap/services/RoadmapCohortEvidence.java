package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CohortLocalEvidence;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Una cohorte con roadmaps vigentes en la organización vinculada ya fue
 * aceptada por Courses en esa organización (#474). Los roadmaps se filtran
 * por la organización del contexto, así que no confirman cohortes ajenas.
 */
@Component
@RequiredArgsConstructor
public final class RoadmapCohortEvidence implements CohortLocalEvidence {

    /** Roadmaps de la organización vinculada. */
    private final RoadmapRepository roadmaps;

    @Override
    public boolean knows(UUID courseCohortId) {
        return roadmaps.existsByCourseCohortId(courseCohortId);
    }
}
