package com.utn.tpi.roadmap.services.groups;

import java.util.List;
import java.util.UUID;

/**
 * Unidades de un alumno según sus comisiones (HU-44, T-44.1). Solo resuelve la
 * pertenencia a comisiones: una unidad visible acá puede tener además
 * condiciones {@code DATE} o {@code SECTION_COMPLETED}, que evalúan otras tareas.
 * @param groups una entrada por cada comisión del alumno, ordenadas por nombre;
 *               vacío si no pertenece a ninguna
 * @param sectionIdsWithoutGroupRestriction unidades sin restricción por comisión,
 *               en orden: las ve cualquier alumno, tenga comisión o no
 * @param unresolvedSectionIds unidades con sección asociada que Courses no
 *               encontró, en orden: no se muestran en ninguna vista
 */
@SuppressWarnings("PMD.CommentSize")
public record StudentGroupUnits(List<GroupUnits> groups, List<UUID> sectionIdsWithoutGroupRestriction,
                                List<UUID> unresolvedSectionIds) {

    /** Copia defensiva de las listas. */
    public StudentGroupUnits {
        groups = List.copyOf(groups);
        sectionIdsWithoutGroupRestriction = List.copyOf(sectionIdsWithoutGroupRestriction);
        unresolvedSectionIds = List.copyOf(unresolvedSectionIds);
    }
}
