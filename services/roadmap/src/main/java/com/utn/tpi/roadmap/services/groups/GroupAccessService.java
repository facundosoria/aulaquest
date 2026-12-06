package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Decide si un alumno puede actuar sobre un nodo según sus comisiones
 * (HU-44, T-44.3). Lo usan el gate, el inicio de un desafío y el registro de
 * una lectura, con la misma regla de {@link GroupVisibilityRules}. A
 * diferencia de la vista del recorrido, mira todas las comisiones del alumno
 * y no la elegida en el selector.
 * <p>Se evalúa primero la restricción de la <b>sección</b> del nodo y después
 * la de la <b>actividad/nodo</b> ({@code content_id} de Courses, si tiene):
 * cada una decide por comisión y la de la sección gana si deniega. La consulta
 * está acotada al nodo evaluado: un nodo manual o sin actividad solo consulta
 * la sección, y las comisiones del alumno se leen una sola vez y únicamente si
 * alguna restricción aplicable está limitada a comisiones.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class GroupAccessService {

    /** Comisiones de Courses (T-10.2). */
    private final CourseGroupsClient groups;

    /** Restricciones de sección y de actividad de Courses (T-44.1, T-44.3). */
    private final CourseRestrictionsClient restrictions;

    /** Configuración del cliente de restricciones: zona de las condiciones {@code DATE}. */
    private final CourseRestrictionsProperties restrictionProperties;

    /**
     * Acceso del alumno a un nodo: primero su sección y después su actividad.
     * No valida la matrícula: quien llama ya la comprobó antes de consultar
     * comisiones.
     * <p>La sección es el ancla real del nodo a Courses; una sección que
     * Courses no reconoce deja el nodo sin resolver. La actividad, en cambio,
     * exige el {@code course_activity_id} de Courses, que hoy Roadmap no tiene
     * (su {@code content_id} es un id de contenido, no de actividad): quien
     * llama pasa {@code null} y la restricción de actividad no interviene. Si
     * en el futuro se conoce el id de actividad, una actividad que Courses no
     * reconoce es "sin restricción", nunca un nodo sin resolver.
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @param courseSectionId sección de Courses del nodo; null si es manual
     * @param courseActivityId actividad de Courses del nodo; null si no se conoce
     * @return el acceso según todas las comisiones del alumno
     * @throws ApiException 503 si Courses no responde; nunca se asume acceso
     */
    public UnitGroupAccess accessOf(UUID courseCohortId, UUID studentId,
                                    UUID courseSectionId, UUID courseActivityId) {
        StudentGroupIds studentGroupIds = studentGroupIds(courseCohortId, studentId);
        UnitGroupAccess section = accessOfTarget(courseSectionId, restrictions::restrictionsOf, studentGroupIds, true);
        if (section != UnitGroupAccess.ALLOWED) {
            return section;
        }
        return accessOfTarget(courseActivityId, restrictions::restrictionsOfActivities, studentGroupIds, false);
    }

    /**
     * Acceso del alumno a un nodo evaluando comisiones y ventanas de fecha
     * (HU-44, T-44.3; acta T-10.1 §3.4 y §3.6). Igual que {@link #accessOf}
     * pero, además de las condiciones {@code GROUP}, evalúa las {@code DATE}
     * con la zona de Courses.
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @param courseSectionId sección de Courses del nodo; null si es manual
     * @param courseActivityId actividad de Courses del nodo; null si no se conoce
     * @return el acceso según comisiones y fechas del alumno
     * @throws ApiException 503 si Courses no responde; nunca se asume acceso
     */
    public UnitAccess accessIncludingDates(UUID courseCohortId, UUID studentId,
                                           UUID courseSectionId, UUID courseActivityId) {
        StudentGroupIds studentGroupIds = studentGroupIds(courseCohortId, studentId);
        LocalDateTime now = LocalDateTime.now(restrictionProperties.zone());
        UnitAccess section = accessOfTargetIncludingDates(
                courseSectionId, restrictions::restrictionsOf, studentGroupIds, true, now);
        if (section != UnitAccess.ALLOWED) {
            return section;
        }
        return accessOfTargetIncludingDates(
                courseActivityId, restrictions::restrictionsOfActivities, studentGroupIds, false, now);
    }

    /**
     * Acceso por lote con las mismas reglas del gate, sin una llamada por nodo.
     * @param courseCohortId cohorte del recorrido
     * @param studentId alumno consultado
     * @param courseSectionIds secciones distintas de Courses
     * @return decisiones por sección; una sección ausente queda sin resolver
     */
    public Map<UUID, UnitAccess> accessBySectionIncludingDates(UUID courseCohortId, UUID studentId,
                                                              Collection<UUID> courseSectionIds) {
        if (courseSectionIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = Set.copyOf(courseSectionIds);
        Map<UUID, SectionGroupRestriction> fetched = restrictions.restrictionsOf(ids);
        StudentGroupIds memberships = studentGroupIds(courseCohortId, studentId);
        LocalDateTime now = LocalDateTime.now(restrictionProperties.zone());
        Map<UUID, UnitAccess> decisions = new LinkedHashMap<>();
        ids.forEach(id -> {
            SectionGroupRestriction restriction = fetched.get(id);
            decisions.put(id, restriction == null ? UnitAccess.UNRESOLVED
                    : UnitRestrictionRules.evaluate(restriction, memberships::ids, now));
        });
        return Map.copyOf(decisions);
    }

    /**
     * Acceso del alumno a un objetivo evaluando sus comisiones y sus fechas.
     * @param courseTargetId objetivo de Courses; null = general, sin restricción
     * @param fetchSource lector de restricciones del tipo de objetivo
     * @param studentGroupIds comisiones del alumno, resueltas solo si hacen falta
     * @param unresolvedWhenMissing true si Courses debe reconocer el objetivo (sección)
     * @param now instante de evaluación en la zona de Courses
     * @return el acceso al objetivo
     * @throws ApiException 503 si Courses no responde
     */
    private UnitAccess accessOfTargetIncludingDates(UUID courseTargetId,
                                                    Function<Collection<UUID>, Map<UUID, SectionGroupRestriction>>
                                                            fetchSource,
                                                    StudentGroupIds studentGroupIds,
                                                    boolean unresolvedWhenMissing, LocalDateTime now) {
        if (courseTargetId == null) {
            return UnitAccess.ALLOWED;
        }
        SectionGroupRestriction restriction = fetchSource.apply(List.of(courseTargetId)).get(courseTargetId);
        if (restriction == null) {
            return unresolvedWhenMissing ? UnitAccess.UNRESOLVED : UnitAccess.ALLOWED;
        }
        return UnitRestrictionRules.evaluate(restriction, studentGroupIds::ids, now);
    }

    /**
     * Comisiones del alumno, leídas de Courses a lo sumo una vez por consulta
     * y solo si alguna restricción aplicable está limitada a comisiones.
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @return el lector perezoso de comisiones
     */
    private StudentGroupIds studentGroupIds(UUID courseCohortId, UUID studentId) {
        return new StudentGroupIds(() -> groups.groupsByStudent(courseCohortId)
                .getOrDefault(studentId, List.of()).stream()
                .map(CourseGroup::id)
                .collect(Collectors.toSet()));
    }

    /**
     * Acceso del alumno a un objetivo (sección o actividad) de Courses.
     * @param courseTargetId objetivo de Courses; null = general, sin restricción
     * @param fetchSource lector de restricciones del tipo de objetivo
     * @param studentGroupIds comisiones del alumno, resueltas solo si hacen falta
     * @param unresolvedWhenMissing true si Courses debe reconocer el objetivo (sección);
     *                              false si un objetivo ausente es "sin restricción" (actividad)
     * @return el acceso al objetivo
     * @throws ApiException 503 si Courses no responde
     */
    private UnitGroupAccess accessOfTarget(UUID courseTargetId,
                                           Function<Collection<UUID>, Map<UUID, SectionGroupRestriction>> fetchSource,
                                           StudentGroupIds studentGroupIds, boolean unresolvedWhenMissing) {
        if (courseTargetId == null) {
            return UnitGroupAccess.ALLOWED;
        }
        SectionGroupRestriction restriction = fetchSource.apply(List.of(courseTargetId)).get(courseTargetId);
        if (restriction == null) {
            return unresolvedWhenMissing ? UnitGroupAccess.UNRESOLVED : UnitGroupAccess.ALLOWED;
        }
        if (!restriction.restrictsByGroup()) {
            return UnitGroupAccess.ALLOWED;
        }
        Set<UUID> groupIds = studentGroupIds.ids();
        boolean inAnAllowedGroup = groupIds.stream()
                .anyMatch(groupId -> GroupVisibilityRules.isVisibleIn(groupId, restriction));
        return inAnAllowedGroup ? UnitGroupAccess.ALLOWED : UnitGroupAccess.RESTRICTED;
    }

    /**
     * Exige que la unidad tenga una sección que Courses reconoce. Es el
     * rechazo del gate para una unidad no resuelta: un 403 con código propio,
     * sin inventar un motivo funcional.
     * @param access acceso ya calculado
     * @param nodeId nodo sobre el que se quiso actuar
     * @throws ApiException 403 {@code node.unit-unresolved} si la unidad no se pudo resolver
     */
    public void requireResolved(UnitGroupAccess access, UUID nodeId) {
        if (access == UnitGroupAccess.UNRESOLVED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.unit-unresolved", nodeId);
        }
    }

    /**
     * Exige que la unidad tenga una sección que Courses reconoce, para el
     * acceso que además evalúa fechas.
     * @param access acceso ya calculado
     * @param nodeId nodo sobre el que se quiso actuar
     * @throws ApiException 403 {@code node.unit-unresolved} si la unidad no se pudo resolver
     */
    public void requireResolved(UnitAccess access, UUID nodeId) {
        if (access == UnitAccess.UNRESOLVED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.unit-unresolved", nodeId);
        }
    }

    /**
     * Exige acceso al nodo para una acción del alumno que modifica su progreso
     * (iniciar un desafío o registrar una lectura).
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @param courseSectionId sección de Courses del nodo; null si es manual
     * @param courseActivityId actividad de Courses del nodo; null si no tiene
     * @param nodeId nodo sobre el que se quiere actuar
     * @throws ApiException 403 {@code group.restricted} si la sección o la actividad del
     *                      nodo es de otra comisión; 403 {@code node.unit-unresolved} si no
     *                      se pudo resolver; 503 si Courses no responde
     */
    public void requireAccess(UUID courseCohortId, UUID studentId,
                              UUID courseSectionId, UUID courseActivityId, UUID nodeId) {
        UnitGroupAccess access = accessOf(courseCohortId, studentId, courseSectionId, courseActivityId);
        requireResolved(access, nodeId);
        if (access == UnitGroupAccess.RESTRICTED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "group.restricted", nodeId);
        }
    }

    /**
     * Exige acceso al nodo para una acción del alumno evaluando comisiones y
     * ventanas {@code DATE}. Es la versión con fechas de {@link #requireAccess}:
     * el contenido no se lee antes de la apertura ni después del cierre.
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @param courseSectionId sección de Courses del nodo; null si es manual
     * @param courseActivityId actividad de Courses del nodo; null si no tiene
     * @param nodeId nodo sobre el que se quiere actuar
     * @throws ApiException 403 {@code group.restricted} si la comisión no alcanza;
     *                      403 {@code date.restricted} si la ventana no está abierta;
     *                      403 {@code node.unit-unresolved} si no se pudo resolver;
     *                      503 si Courses no responde
     */
    public void requireAccessIncludingDates(UUID courseCohortId, UUID studentId,
                                            UUID courseSectionId, UUID courseActivityId, UUID nodeId) {
        UnitAccess access = accessIncludingDates(courseCohortId, studentId, courseSectionId, courseActivityId);
        requireResolved(access, nodeId);
        if (access == UnitAccess.GROUP_RESTRICTED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "group.restricted", nodeId);
        }
        if (access == UnitAccess.DATE_RESTRICTED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "date.restricted", nodeId);
        }
    }

    /**
     * Comisiones del alumno, leídas de Courses a lo sumo una vez por consulta
     * y solo si alguna restricción aplicable está limitada a comisiones.
     */
    private static final class StudentGroupIds {

        /** Origen perezoso de las comisiones del alumno. */
        private final Supplier<Set<UUID>> source;

        /** Comisiones ya resueltas. */
        private Set<UUID> resolved;

        /**
         * Crea el lector perezoso.
         * @param origin origen de las comisiones del alumno
         */
        private StudentGroupIds(Supplier<Set<UUID>> origin) {
            this.source = origin;
        }

        /**
         * Comisiones del alumno, memorizadas.
         * @return los ids de comisión
         */
        private Set<UUID> ids() {
            if (resolved == null) {
                resolved = source.get();
            }
            return resolved;
        }
    }
}
