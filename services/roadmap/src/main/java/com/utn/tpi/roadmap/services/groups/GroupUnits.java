package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;

import java.util.List;
import java.util.UUID;

/**
 * Unidades que un alumno ve en la vista de una de sus comisiones (HU-44, T-44.1).
 * @param group comisión de Courses
 * @param sectionIds unidades (secciones del roadmap) visibles, en orden
 */
public record GroupUnits(CourseGroup group, List<UUID> sectionIds) {

    /** Copia defensiva de las unidades. */
    public GroupUnits {
        sectionIds = List.copyOf(sectionIds);
    }
}
