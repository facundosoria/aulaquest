package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Qué roadmaps del curso ve un alumno según sus comisiones (HU-61, T-61.2):
 * los marcados para todos y los asignados a alguna de sus comisiones. Courses
 * se consulta sin transacción abierta y solo si algún roadmap está limitado a
 * comisiones.
 */
@Service
@RequiredArgsConstructor
public class RoadmapVisibilityService {

    /** Comisiones de Courses (T-10.2). */
    private final CourseGroupsClient groups;

    /** Roadmaps vigentes, con sus comisiones. */
    private final RoadmapRepository roadmaps;

    /**
     * Roadmaps vigentes del curso que ve el alumno.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return los roadmaps visibles, sin orden
     * @throws ApiException 503 si Courses no responde; nunca se asume acceso
     */
    public List<RoadmapEntity> visibleTo(UUID courseCohortId, UUID studentId) {
        List<RoadmapEntity> all = roadmaps.findWithGroupsByCourseCohortId(courseCohortId).stream()
                .filter(roadmap -> !roadmap.isHidden())
                .toList();
        if (all.stream().allMatch(RoadmapEntity::isVisibleToAll)) {
            return all;
        }
        Set<UUID> studentGroups = groupsOf(courseCohortId, studentId);
        return all.stream().filter(roadmap -> isVisible(roadmap, studentGroups)).toList();
    }

    /**
     * Exige que el alumno vea el roadmap. Si no existe no decide: el 404 lo
     * da quien resuelve la ruta.
     * @param roadmapId roadmap de la URL
     * @param studentId alumno
     * @throws ApiException 404 si está oculto; 403 {@code roadmap.not-visible}
     *                      si es de otra comisión; 503 si Courses no responde
     */
    public void requireVisible(UUID roadmapId, UUID studentId) {
        roadmaps.findWithGroupsById(roadmapId).ifPresent(roadmap -> {
            if (roadmap.isHidden()) {
                throw new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", roadmapId);
            }
            if (!roadmap.isVisibleToAll() && !isVisible(roadmap, groupsOf(roadmap.getCourseCohortId(), studentId))) {
                throw new ApiException(HttpStatus.FORBIDDEN, "roadmap.not-visible", roadmapId);
            }
        });
    }

    /**
     * Si el roadmap entra en la vista de una comisión.
     * @param roadmap roadmap con sus comisiones cargadas
     * @param groupId comisión
     * @return true si la comisión lo ve
     */
    public boolean visibleToGroup(RoadmapEntity roadmap, UUID groupId) {
        return isVisible(roadmap, Set.of(groupId));
    }

    /**
     * Regla de HU-61: lo ven todos, o comparte al menos una comisión con el alumno.
     * @param roadmap roadmap con sus comisiones cargadas
     * @param studentGroups comisiones del alumno
     * @return true si el alumno lo ve
     */
    static boolean isVisible(RoadmapEntity roadmap, Set<UUID> studentGroups) {
        return roadmap.isVisibleToAll() || roadmap.getGroupIds().stream().anyMatch(studentGroups::contains);
    }

    private Set<UUID> groupsOf(UUID courseCohortId, UUID studentId) {
        return groups.groupsByStudent(courseCohortId).getOrDefault(studentId, List.of()).stream()
                .map(CourseGroup::id)
                .collect(Collectors.toSet());
    }
}
