package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Alcance de visibilidad de un nodo del roadmap (regla (c), HU-17/HU-36).
 * Resume, para un alumno, la conjunción de las restricciones por comisión de
 * la sección y de la actividad del nodo, con la misma semántica que
 * {@link GroupVisibilityRules}: {@code ANY} exige pertenecer a alguna de las
 * comisiones de la condición y {@code ALL} a todas. Las condiciones
 * {@code DATE} y {@code SECTION_COMPLETED} no restringen el alcance: no
 * aparecen en {@code groupIds}.
 * <p>La regla (c) exige que un prerrequisito no quede fuera del alcance del
 * nodo que lo exige: quien puede ver el nodo tiene que poder ver también su
 * prerrequisito. {@link #covers(NodeVisibilityScope)} decide esa contención.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NodeVisibilityScope {

    /** Unidades no resueltas: no ven el nodo ningún alumno. */
    private final boolean unreachable;

    /** Comisiones que el alumno tiene que tener todas (condiciones {@code ALL}). */
    private final Set<UUID> requiredGroups;

    /** Condiciones {@code ANY}: el alumno tiene que tener al menos una comisión. */
    private final List<Set<UUID>> anyOfGroups;

    private NodeVisibilityScope(boolean denied, Set<UUID> required, List<Set<UUID>> alternatives) {
        this.unreachable = denied;
        this.requiredGroups = Set.copyOf(required);
        this.anyOfGroups = List.copyOf(alternatives);
    }

    /**
     * Alcance general: lo ve toda comisión (unidad manual o sin condiciones).
     * @return el alcance sin restricciones por comisión
     */
    public static NodeVisibilityScope universal() {
        return new NodeVisibilityScope(false, Set.of(), List.of());
    }

    /**
     * Alcance no resuelto: su sección o actividad tiene un identificador de
     * Courses que Courses no reconoció. No se concede visibilidad a nadie.
     * @return el alcance inalcanzable
     */
    public static NodeVisibilityScope unresolved() {
        return new NodeVisibilityScope(true, Set.of(), List.of());
    }

    /**
     * Alcance del nodo a partir de sus restricciones de sección y actividad.
     * Una sección con identificador de Courses que no figura en su mapa quedó
     * sin resolver y vuelve inalcanzable al nodo, como en la vista y el gate.
     * La actividad, en cambio, no ancla el nodo a Courses como la sección: si
     * Courses no la reconoce, es "sin restricción", nunca un nodo inalcanzable
     * (hoy Roadmap ni siquiera tiene el {@code course_activity_id} del nodo).
     * @param courseSectionId sección de Courses del nodo; null si es manual
     * @param courseActivityId actividad de Courses del nodo; null si no se conoce
     * @param sectionRestrictions restricción por sección, ya leída de Courses
     * @param activityRestrictions restricción por actividad, ya leída de Courses
     * @return el alcance del nodo
     */
    public static NodeVisibilityScope ofTargets(UUID courseSectionId, UUID courseActivityId,
                                                Map<UUID, SectionGroupRestriction> sectionRestrictions,
                                                Map<UUID, SectionGroupRestriction> activityRestrictions) {
        if (courseSectionId != null && !sectionRestrictions.containsKey(courseSectionId)) {
            return unresolved();
        }
        List<SectionGroupRestriction> targets = new ArrayList<>();
        if (courseSectionId != null) {
            targets.add(sectionRestrictions.get(courseSectionId));
        }
        if (courseActivityId != null && activityRestrictions.containsKey(courseActivityId)) {
            targets.add(activityRestrictions.get(courseActivityId));
        }
        return of(targets);
    }

    /**
     * Combina las restricciones de los objetivos de un nodo (sección y
     * actividad) en un único alcance: el alumno tiene que cumplir todas.
     * @param restrictions restricciones por objetivo; una sin condiciones no aporta
     * @return el alcance combinado
     */
    public static NodeVisibilityScope of(List<SectionGroupRestriction> restrictions) {
        List<SectionGroupRestriction> grouped = restrictions.stream()
                .filter(Objects::nonNull)
                .filter(SectionGroupRestriction::restrictsByGroup)
                .toList();
        Set<UUID> required = grouped.stream()
                .filter(restriction -> restriction.operator() == SectionGroupRestriction.Operator.ALL)
                .flatMap(restriction -> restriction.groupIds().stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<Set<UUID>> anyOf = grouped.stream()
                .filter(restriction -> restriction.operator() == SectionGroupRestriction.Operator.ANY)
                .map(restriction -> Set.copyOf(restriction.groupIds()))
                .toList();
        return new NodeVisibilityScope(false, required, anyOf);
    }

    /**
     * Indica si este alcance (el del prerrequisito) contiene al del nodo que lo
     * exige: todo alumno que ve el nodo dependiente también ve el prerrequisito.
     * Busca un contraejemplo: una pertenencia a comisiones que vea al
     * dependiente y no al prerrequisito.
     * @param dependent alcance del nodo que exige el prerrequisito
     * @return true si el prerrequisito nunca queda fuera del alcance del nodo
     */
    public boolean covers(NodeVisibilityScope dependent) {
        if (dependent.unreachable) {
            return true;
        }
        if (unreachable) {
            return false;
        }
        return coversRequired(dependent) && coversAnyOf(dependent);
    }

    /**
     * Una condición {@code ALL} del prerrequisito se pierde si el dependiente
     * no la fuerza y una pertenencia puede excluir su comisión.
     * @param dependent alcance del nodo dependiente
     * @return false si hay un requerimiento no forzado
     */
    private boolean coversRequired(NodeVisibilityScope dependent) {
        for (UUID group : requiredGroups) {
            boolean forced = dependent.requiredGroups.contains(group)
                    || dependent.anyOfGroups.contains(Set.of(group));
            if (!forced) {
                return false;
            }
        }
        return true;
    }

    /**
     * Una condición {@code ANY} del prerrequisito se pierde si el dependiente
     * no la fuerza y una pertenencia puede evitar todas sus comisiones.
     * @param dependent alcance del nodo dependiente
     * @return false si hay una condición no forzada
     */
    private boolean coversAnyOf(NodeVisibilityScope dependent) {
        for (Set<UUID> condition : anyOfGroups) {
            boolean forced = !Collections.disjoint(dependent.requiredGroups, condition)
                    || dependent.anyOfGroups.stream().anyMatch(condition::containsAll);
            if (!forced) {
                return false;
            }
        }
        return true;
    }

    /**
     * Igualdad por alcance efectivo.
     * @param other objeto a comparar
     * @return true si representan el mismo alcance
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NodeVisibilityScope scope)) {
            return false;
        }
        return unreachable == scope.unreachable
                && requiredGroups.equals(scope.requiredGroups)
                && anyOfGroups.equals(scope.anyOfGroups);
    }

    /**
     * Hash del alcance efectivo.
     * @return el hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(unreachable, requiredGroups, anyOfGroups);
    }
}
