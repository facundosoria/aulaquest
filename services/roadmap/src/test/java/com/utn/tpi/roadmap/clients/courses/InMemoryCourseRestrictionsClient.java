package com.utn.tpi.roadmap.clients.courses;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Doble en memoria de las restricciones de sección y de actividad de Courses
 * (HU-44, T-44.1/T-44.3). Vive en {@code src/test} y solo se publica con
 * {@code app.clients.course-restrictions.mode=stub}. Arranca sin restricciones:
 * un objetivo no registrado responde el default de Courses (sin condiciones).
 */
public final class InMemoryCourseRestrictionsClient implements CourseRestrictionsClient {

    /** Restricción registrada por sección de Courses. */
    private final Map<UUID, SectionGroupRestriction> restrictions = new ConcurrentHashMap<>();

    /** Secciones que Courses no encuentra (404). */
    private final Set<UUID> missing = ConcurrentHashMap.newKeySet();

    /** Restricción registrada por actividad/nodo de Courses. */
    private final Map<UUID, SectionGroupRestriction> activityRestrictions = new ConcurrentHashMap<>();

    /** Actividades que Courses no encuentra (404). */
    private final Set<UUID> missingActivities = ConcurrentHashMap.newKeySet();

    /** Si Courses no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    @Override
    public Map<UUID, SectionGroupRestriction> restrictionsOf(Collection<UUID> courseSectionIds) {
        return resolve(courseSectionIds, restrictions, missing);
    }

    @Override
    public Map<UUID, SectionGroupRestriction> restrictionsOfActivities(Collection<UUID> courseActivityIds) {
        return resolve(courseActivityIds, activityRestrictions, missingActivities);
    }

    /**
     * Resuelve los objetivos registrados; los que Courses no encuentra no figuran.
     * @param ids secciones o actividades pedidas
     * @param registered restricciones registradas
     * @param notFound objetivos que Courses no encuentra
     * @return restricción por objetivo resuelto
     * @throws RestrictionsUnavailableException si Courses no responde
     */
    private Map<UUID, SectionGroupRestriction> resolve(Collection<UUID> ids,
                                                       Map<UUID, SectionGroupRestriction> registered,
                                                       Set<UUID> notFound) {
        if (unavailable.get()) {
            throw new RestrictionsUnavailableException(new IllegalStateException("Courses no responde (doble)"));
        }
        Map<UUID, SectionGroupRestriction> result = new LinkedHashMap<>();
        for (UUID id : ids) {
            if (!notFound.contains(id)) {
                result.put(id, registered.getOrDefault(id, SectionGroupRestriction.NONE));
            }
        }
        return result;
    }

    /**
     * Limita una sección a las comisiones dadas.
     * @param courseSectionId sección de Courses
     * @param operator operador sobre las condiciones
     * @param groupIds comisiones de sus condiciones {@code GROUP}
     */
    public void restrict(UUID courseSectionId, SectionGroupRestriction.Operator operator, UUID... groupIds) {
        restrictions.put(courseSectionId, new SectionGroupRestriction(operator, List.of(groupIds)));
    }

    /**
     * Limita una actividad/nodo a las comisiones dadas.
     * @param courseActivityId actividad de Courses
     * @param operator operador sobre las condiciones
     * @param groupIds comisiones de sus condiciones {@code GROUP}
     */
    public void restrictActivity(UUID courseActivityId, SectionGroupRestriction.Operator operator, UUID... groupIds) {
        activityRestrictions.put(courseActivityId, new SectionGroupRestriction(operator, List.of(groupIds)));
    }

    /**
     * Registra la restricción completa de una sección, con sus condiciones
     * {@code GROUP} y {@code DATE}.
     * @param courseSectionId sección de Courses
     * @param restriction restricción a registrar
     */
    public void put(UUID courseSectionId, SectionGroupRestriction restriction) {
        restrictions.put(courseSectionId, restriction);
    }

    /**
     * Registra la restricción completa de una actividad, con sus condiciones
     * {@code GROUP} y {@code DATE}.
     * @param courseActivityId actividad de Courses
     * @param restriction restricción a registrar
     */
    public void putActivity(UUID courseActivityId, SectionGroupRestriction restriction) {
        activityRestrictions.put(courseActivityId, restriction);
    }

    /**
     * Simula que Courses no encuentra la sección (404): no figura en el resultado.
     * @param courseSectionId sección inexistente o inactiva en Courses
     */
    public void markMissing(UUID courseSectionId) {
        missing.add(courseSectionId);
    }

    /**
     * Simula que Courses no encuentra la actividad (404): no figura en el resultado.
     * @param courseActivityId actividad inexistente o inactiva en Courses
     */
    public void markActivityMissing(UUID courseActivityId) {
        missingActivities.add(courseActivityId);
    }

    /**
     * Simula que Courses no responde.
     * @param down true para que la próxima llamada falle
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        restrictions.clear();
        missing.clear();
        activityRestrictions.clear();
        missingActivities.clear();
        unavailable.set(false);
    }
}
