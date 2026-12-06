package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Comisión con la que un alumno ve su recorrido y su avance (HU-44, T-44.2).
 * @param availableGroups comisiones del alumno, ordenadas por nombre; vacío si no tiene
 * @param selectedGroupId comisión elegida; null si el alumno no pertenece a ninguna
 * @param visibleSectionIds unidades que entran en la vista; el resto no se muestra ni cuenta
 */
@SuppressWarnings("PMD.CommentSize")
public record GroupSelection(List<CourseGroup> availableGroups, UUID selectedGroupId,
                             Set<UUID> visibleSectionIds) {

    /** Copia defensiva de las colecciones. */
    public GroupSelection {
        availableGroups = List.copyOf(availableGroups);
        visibleSectionIds = Set.copyOf(visibleSectionIds);
    }
}
