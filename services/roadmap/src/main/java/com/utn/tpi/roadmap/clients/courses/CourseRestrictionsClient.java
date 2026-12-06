package com.utn.tpi.roadmap.clients.courses;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Lectura de las restricciones de acceso de las secciones y de las
 * actividades de Courses (HU-44, T-44.1; acta
 * {@code docs/contracts/courses-grupos-t-10-1.md} §3.4 y §3.4.1).
 * Courses solo expone la configuración: la evalúa Roadmap.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseRestrictionsClient {

    /**
     * Restricción de cada sección pedida. Una sección que Courses no encuentra
     * (404) no figura en el resultado: quien consume no debe tomarla como "sin
     * restricción".
     * @param courseSectionIds secciones de Courses; vacío no genera llamadas
     * @return restricción por {@code courseSectionId}
     * @throws RestrictionsUnavailableException si Courses no responde o rechaza la llamada
     */
    Map<UUID, SectionGroupRestriction> restrictionsOf(Collection<UUID> courseSectionIds);

    /**
     * Restricción de cada actividad/nodo pedido (acta T-10.1 §3.4.1), con el
     * mismo envelope que las secciones. Una actividad que Courses no encuentra
     * (404) no figura en el resultado: quien consume no debe tomarla como "sin
     * restricción".
     * @param courseActivityIds actividades de Courses; vacío no genera llamadas
     * @return restricción por {@code courseActivityId}
     * @throws RestrictionsUnavailableException si Courses no responde o rechaza la llamada
     */
    Map<UUID, SectionGroupRestriction> restrictionsOfActivities(Collection<UUID> courseActivityIds);
}
