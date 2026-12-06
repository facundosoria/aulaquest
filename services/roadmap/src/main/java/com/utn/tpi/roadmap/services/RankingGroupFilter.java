package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.GroupOption;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Resuelve los alumnos de una comisión para filtrar el ranking
 * y las opciones disponibles (HU-45, T-45.9).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RankingGroupFilter {

    /** Comisiones de la cohorte (Courses). */
    private final CourseGroupsClient groups;

    /**
     * Resultado de resolver el filtro por comisión y opciones (T-45.9).
     * @param members alumnos de la comisión para filtrar; vacío si no aplica
     * @param availableGroups comisiones a mostrar en el selector
     */
    public record FilterResult(Optional<Set<UUID>> members, List<GroupOption> availableGroups) {
    }

    /**
     * Resuelve los alumnos a filtrar y opciones para el alumno (T-45.9).
     * @param courseCohortId cohorte consultada
     * @param studentId alumno que consulta
     * @param groupId comisión aplicada o null para toda la cohorte
     * @return miembros del filtro y opciones del alumno para el selector
     */
    public FilterResult forStudent(UUID courseCohortId, UUID studentId, UUID groupId) {
        if (groupId == null) {
            Map<UUID, List<CourseGroup>> byStudent;
            try {
                byStudent = groups.groupsByStudent(courseCohortId);
            } catch (ApiException ex) {
                log.warn("Courses no devolvió las comisiones del alumno para ranking: "
                        + "courseCohortId={}, studentId={}", courseCohortId, studentId, ex);
                return new FilterResult(Optional.empty(), List.of());
            }
            return new FilterResult(Optional.empty(), toOptions(byStudent.getOrDefault(studentId, List.of())));
        }
        Map<UUID, List<CourseGroup>> byStudent = groups.groupsByStudent(courseCohortId);
        List<CourseGroup> studentGroups = byStudent.getOrDefault(studentId, List.of());
        if (!belongs(studentGroups, groupId)) {
            log.info("Rechazo de ranking por no pertenecer a la comisión: courseCohortId={}, studentId={}, groupId={}",
                    courseCohortId, studentId, groupId);
            throw new ApiException(HttpStatus.FORBIDDEN, "group.not-member", courseCohortId);
        }
        return new FilterResult(Optional.of(membersOf(byStudent, groupId)), toOptions(studentGroups));
    }

    /**
     * Resuelve los alumnos a filtrar y opciones para el staff (T-45.9).
     * @param courseCohortId cohorte consultada
     * @param groupId comisión aplicada o null para toda la cohorte
     * @return miembros del filtro y todas las comisiones de la cohorte
     */
    public FilterResult forStaff(UUID courseCohortId, UUID groupId) {
        if (groupId == null) {
            List<CourseGroup> cohortGroups;
            try {
                cohortGroups = groups.groupsOf(courseCohortId);
            } catch (ApiException ex) {
                log.warn("Courses no devolvió las comisiones de la cohorte para ranking de staff: "
                        + "courseCohortId={}", courseCohortId, ex);
                return new FilterResult(Optional.empty(), List.of());
            }
            return new FilterResult(Optional.empty(), toOptions(cohortGroups));
        }
        List<CourseGroup> cohortGroups = groups.groupsOf(courseCohortId);
        if (cohortGroups.stream().noneMatch(group -> group.id().equals(groupId))) {
            log.info("Comisión inexistente en la cohorte: courseCohortId={}, groupId={}", courseCohortId, groupId);
            throw new ApiException(HttpStatus.NOT_FOUND, "group.not-found", groupId);
        }
        Map<UUID, List<CourseGroup>> byStudent = groups.groupsByStudent(courseCohortId);
        return new FilterResult(Optional.of(membersOf(byStudent, groupId)), toOptions(cohortGroups));
    }

    private static List<GroupOption> toOptions(List<CourseGroup> courseGroups) {
        return courseGroups.stream()
                .map(group -> new GroupOption(group.id(), group.name()))
                .toList();
    }

    private static boolean belongs(List<CourseGroup> studentGroups, UUID groupId) {
        return studentGroups.stream().anyMatch(group -> group.id().equals(groupId));
    }

    private static Set<UUID> membersOf(Map<UUID, List<CourseGroup>> byStudent, UUID groupId) {
        return byStudent.entrySet().stream()
                .filter(entry -> belongs(entry.getValue(), groupId))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }
}
