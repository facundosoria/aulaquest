package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapRef;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Resuelve con qué comisión ve un alumno su recorrido y su avance (HU-44,
 * T-44.2) y autoriza el pedido. Es el filtro que reutilizan el recorrido y el
 * progreso.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class GroupSelectionService {

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Unidades visibles por comisión (T-44.1). */
    private final GroupUnitsService groupUnits;

    /** Comisiones de Courses (T-10.2). */
    private final CourseGroupsClient groups;

    /**
     * Unidades que ve una comisión, para el staff que filtra el roadmap por
     * ella (por ejemplo, un curso con un solo roadmap y varias comisiones).
     * No exige matrícula: el acceso al curso ya lo validó la ruta.
     * @param ref roadmap principal del curso o pedido por id
     * @param groupId comisión elegida por el docente
     * @return las unidades generales y las restringidas a esa comisión
     * @throws ApiException 403 si la comisión no es del curso; 503 si Courses no responde
     */
    public Set<UUID> sectionIdsForStaff(RoadmapRef ref, UUID groupId) {
        UUID courseCohortId = ref.courseCohortId();
        boolean ofCourse = groups.groupsOf(courseCohortId).stream()
                .anyMatch(group -> group.id().equals(groupId));
        if (!ofCourse) {
            throw notMember(courseCohortId);
        }
        return Set.copyOf(groupUnits.contextOf(ref).sectionIdsOfGroup(groupId));
    }

    /**
     * Comisión con la que el alumno ve la cohorte. Valida primero la
     * matrícula activa: una lista vacía de comisiones nunca concede acceso.
     * Con una sola comisión la elige sola; con varias exige {@code groupId}.
     * La matrícula y las comisiones son las del curso del roadmap; las
     * unidades, las del roadmap que resolvió la ruta (T-17.2).
     * @param ref roadmap principal del curso o pedido por id
     * @param studentId alumno que consulta lo suyo
     * @param requestedGroupId comisión pedida; null si no se indicó
     * @return la selección
     * @throws ApiException 403 sin matrícula activa o si la comisión no es del alumno;
     *                      400 si tiene varias y no eligió; 404 sin roadmap; 503 si Courses no responde
     */
    public Optional<GroupSelection> selectionFor(RoadmapRef ref, UUID studentId, UUID requestedGroupId) {
        UUID courseCohortId = ref.courseCohortId();
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        StudentGroupUnits units = groupUnits.contextOf(ref).unitsOf(studentId);
        List<CourseGroup> available = units.groups().stream().map(GroupUnits::group).toList();
        if (available.isEmpty()) {
            if (requestedGroupId != null) {
                throw notMember(courseCohortId);
            }
            return Optional.of(new GroupSelection(
                    available, null, Set.copyOf(units.sectionIdsWithoutGroupRestriction())));
        }
        if (requestedGroupId == null && available.size() > 1) {
            throw new GroupSelectionRequiredException(available);
        }
        UUID selected = requestedGroupId == null ? available.get(0).id() : requestedGroupId;
        GroupUnits view = units.groups().stream()
                .filter(candidate -> candidate.group().id().equals(selected))
                .findFirst()
                .orElseThrow(() -> notMember(courseCohortId));
        return Optional.of(new GroupSelection(available, selected, Set.copyOf(view.sectionIds())));
    }

    /**
     * Comisión ajena, de otra cohorte o inexistente: se responde igual, para
     * no exponer qué comisiones existen.
     * @param courseCohortId cohorte consultada
     * @return el 403 a lanzar
     */
    private static ApiException notMember(UUID courseCohortId) {
        return new ApiException(HttpStatus.FORBIDDEN, "group.not-member", courseCohortId);
    }
}
