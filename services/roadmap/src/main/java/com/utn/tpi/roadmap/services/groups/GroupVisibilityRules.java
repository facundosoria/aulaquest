package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;

import java.util.UUID;

/**
 * Único lugar que decide si una unidad se ve en la vista de una comisión
 * (HU-44, T-44.1). Solo mira las condiciones {@code GROUP} de la sección:
 * {@code DATE} y {@code SECTION_COMPLETED} no cambian a qué comisión
 * pertenece una unidad.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GroupVisibilityRules {

    private GroupVisibilityRules() {
    }

    /**
     * Indica si una unidad se ve en la vista de una comisión del alumno.
     * Sin condiciones {@code GROUP} la ven todas. Con ellas, la comisión
     * tiene que ser una de las exigidas; todas las condiciones {@code GROUP}
     * se combinan con OR, independientemente del operador general.
     * @param groupId comisión cuya vista se arma
     * @param restriction restricción de la sección de Courses
     * @return true si la unidad se ve en esa comisión
     */
    public static boolean isVisibleIn(UUID groupId, SectionGroupRestriction restriction) {
        return !restriction.restrictsByGroup() || restriction.groupIds().contains(groupId);
    }
}
