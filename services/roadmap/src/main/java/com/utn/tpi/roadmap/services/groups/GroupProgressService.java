package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupProgressView;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupRef;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.StudentRow;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Avance de los alumnos de una comisión, para el profesor (HU-45, T-45.2).
 * Reutiliza la foto de comisiones de T-44.2: Courses se consulta una vez por
 * roadmap visible y cada alumno se evalúa sobre la foto, sin más llamadas.
 * Suma las unidades de todos los roadmaps COURSE que la comisión ve (HU-61);
 * si no ve ninguno, el avance queda vacío. Solo lee.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class GroupProgressService {

    /** Orden de las filas: más XP primero; a igual XP, por alumno. */
    private static final Comparator<StudentRow> BY_XP = Comparator
            .comparingLong(StudentRow::xpTotal).reversed()
            .thenComparing(StudentRow::studentId);

    /** Tope defensivo: una página nunca trae más de esto, aunque el cliente pida más. */
    public static final int MAX_PAGE_SIZE = 200;

    /** Filas por página cuando el cliente no manda size: nadie recibe el roster completo por omisión. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Para pasar una fracción de avance a porcentaje. */
    private static final int PERCENT = 100;

    /** Comisiones de la cohorte (Courses). */
    private final CourseGroupsClient groups;

    /** Foto de comisiones y restricciones de la cohorte (T-44.2). */
    private final GroupUnitsService groupUnits;

    /** Matrículas, para la XP de la cohorte. */
    private final StudentCourseRepository studentCourses;

    /** Nodos disponibles por unidad. */
    private final NodeRepository nodes;

    /** Nodos superados por alumno y unidad. */
    private final CompletedNodeRepository completedNodes;

    /** Contenidos leídos por alumno y unidad: completan los nodos CONTENT. */
    private final ContentReadingRepository readings;

    /** Roadmaps vigentes de la cohorte con sus comisiones (HU-61). */
    private final RoadmapRepository roadmaps;

    /** Qué roadmaps ve la comisión consultada (HU-61). */
    private final RoadmapVisibilityService visibility;

    /**
     * Avance de cada alumno de la comisión, sobre las unidades que ve en
     * ella (pueden no ser las mismas para todos) en todos los roadmaps
     * COURSE visibles. La XP es la de la cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión consultada
     * @return una fila por alumno de la comisión; vacío si no ve ningún roadmap
     * @throws ApiException 404 sin roadmap o comisión ajena; 503 sin Courses
     */
    @Transactional(readOnly = true)
    public GroupProgressView progressOf(UUID courseCohortId, UUID groupId) {
        return progressOf(courseCohortId, groupId, null, null);
    }

    /**
     * Avance paginado: ordena por XP antes de cortar la página.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión consultada
     * @param page página pedida (0-based); nulo = 0
     * @param size filas por página; nulo = todo el roster
     * @return la página pedida con los totales del paginador
     * @throws ApiException 404 sin roadmap o comisión ajena; 503 sin Courses
     */
    @Transactional(readOnly = true)
    public GroupProgressView progressOf(UUID courseCohortId, UUID groupId, Integer page,
                                        Integer size) {
        List<RoadmapEntity> visible = visibleCourseRoadmaps(courseCohortId, groupId);
        CourseGroup group = groups.groupsOf(courseCohortId).stream()
                .filter(candidate -> candidate.id().equals(groupId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "group.not-found", groupId));
        List<CohortGroupContext> contexts = visible.stream()
                .map(roadmap -> groupUnits.contextOf(RoadmapRef.of(roadmap)))
                .toList();
        GroupRef groupRef = new GroupRef(group.id(), group.name());
        if (contexts.isEmpty()) {
            return pageOf(groupRef, List.of(), page, size);
        }
        Map<UUID, Long> xpByStudent = xpByStudent(courseCohortId);
        Map<UUID, Integer> nodesBySection = nodesBySection(visible);
        Map<UUID, Map<UUID, Integer>> completed = progressByStudent(courseCohortId);
        List<StudentRow> rows = rosterOf(contexts.get(0), groupId).stream()
                .map(studentId -> rowOf(studentId, sectionsOf(contexts, studentId, groupId),
                        xpByStudent.getOrDefault(studentId, 0L), nodesBySection,
                        completed.getOrDefault(studentId, Map.of())))
                .sorted(BY_XP)
                .toList();
        return pageOf(groupRef, rows, page, size);
    }

    /**
     * Roadmaps COURSE de la cohorte que ve la comisión (HU-61, T-17.3). Los
     * roadmaps con otro ámbito de XP quedan fuera: el avance por comisión es
     * del curso, igual que el ranking. Una cohorte sin ningún roadmap sigue
     * siendo 404; si tiene roadmaps pero la comisión no ve ninguno, el avance
     * queda vacío.
     * @param courseCohortId cohorte consultada
     * @param groupId comisión consultada
     * @return los roadmaps visibles; vacío si la comisión no ve ninguno
     * @throws ApiException 404 si la cohorte no tiene roadmap
     */
    private List<RoadmapEntity> visibleCourseRoadmaps(UUID courseCohortId, UUID groupId) {
        List<RoadmapEntity> all = roadmaps.findWithGroupsByCourseCohortId(courseCohortId);
        if (all.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseCohortId);
        }
        return all.stream()
                .filter(roadmap -> roadmap.getProgressScope() == ProgressScope.COURSE)
                .filter(roadmap -> visibility.visibleToGroup(roadmap, groupId))
                .toList();
    }

    /**
     * Alumnos que Courses ubica en la comisión. La foto es la misma para
     * todos los roadmaps de la cohorte, así que alcanza la primera.
     * @param context foto de comisiones
     * @param groupId comisión consultada
     * @return los alumnos de la comisión
     */
    private static List<UUID> rosterOf(CohortGroupContext context, UUID groupId) {
        return context.groupsByStudent().entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(candidate -> candidate.id().equals(groupId)))
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * Cuts one page of an already sorted roster and fills the pagination metadata.
     * @param group comisión consultada
     * @param rows roster completo, ya ordenado por XP
     * @param page página pedida (0-based); los negativos se tratan como 0
     * @param size filas por página; nulo devuelve todo el roster
     * @return la página pedida con los totales para el paginador
     */
    private static GroupProgressView pageOf(GroupRef group, List<StudentRow> rows, Integer page,
                                            Integer size) {
        int total = rows.size();
        int averageProgress = averageProgress(rows);
        long averageXp = averageXp(rows);
        int withoutProgress = (int) rows.stream().filter(row -> row.completedNodes() == 0).count();
        if (size == null) {
            return new GroupProgressView(group, total, averageProgress, averageXp, withoutProgress, rows,
                    null, null, null, null);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "group.progress-invalid", "size", size);
        }
        int pageSize = size;
        int current = Math.max(page == null ? 0 : page, 0);
        long offset = (long) current * pageSize;
        int from = offset >= total ? total : (int) offset;
        int to = (int) Math.min((long) from + pageSize, total);
        int totalPages = total == 0 ? 0 : (int) (((long) total + pageSize - 1) / pageSize);
        return new GroupProgressView(group, total, averageProgress, averageXp, withoutProgress,
                rows.subList(from, to), current, pageSize, total, totalPages);
    }

    /**
     * Promedio de avance de toda la comisión, no de una página. Es la cuenta que el front hacía
     * sumando las filas, para que los números no cambien: el avance de cada alumno es sus nodos
     * superados sobre los que ve, y quien no ve ninguno no entra en el promedio.
     * @param rows roster completo
     * @return porcentaje entero de 0 a 100; 0 si ningún alumno ve nodos
     */
    private static int averageProgress(List<StudentRow> rows) {
        double sum = 0;
        int counted = 0;
        for (StudentRow row : rows) {
            if (row.totalNodes() > 0) {
                sum += (double) row.completedNodes() / row.totalNodes();
                counted++;
            }
        }
        return counted == 0 ? 0 : (int) Math.round(sum / counted * PERCENT);
    }

    /**
     * Promedio de XP de la cohorte entre todos los alumnos de la comisión, tengan o no nodos a la vista.
     * @param rows roster completo
     * @return el promedio redondeado; 0 si la comisión no tiene alumnos
     */
    private static long averageXp(List<StudentRow> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        long sum = rows.stream().mapToLong(StudentRow::xpTotal).sum();
        return Math.round((double) sum / rows.size());
    }

    /**
     * Unidades visibles del alumno en la comisión, sumando todos los roadmaps
     * que la comisión ve (HU-61).
     * @param contexts fotos de comisiones, una por roadmap visible
     * @param studentId alumno
     * @param groupId comisión consultada
     * @return los ids de las unidades, sin repetir
     */
    private static List<UUID> sectionsOf(List<CohortGroupContext> contexts, UUID studentId, UUID groupId) {
        return contexts.stream()
                .flatMap(context -> context.unitsOf(studentId).groups().stream())
                .filter(units -> units.group().id().equals(groupId))
                .flatMap(units -> units.sectionIds().stream())
                .distinct()
                .toList();
    }

    /**
     * Nodos disponibles por unidad en los roadmaps visibles. Solo se consultan
     * esos roadmaps para que el denominador no mezcle ámbitos.
     * @param visibleRoadmaps roadmaps visibles de la comisión
     * @return cantidades por unidad; vacío sin roadmaps
     */
    private Map<UUID, Integer> nodesBySection(List<RoadmapEntity> visibleRoadmaps) {
        if (visibleRoadmaps.isEmpty()) {
            return Map.of();
        }
        return toCounts(nodes.countAvailableBySectionInRoadmaps(
                visibleRoadmaps.stream().map(RoadmapEntity::getId).toList()));
    }

    private static StudentRow rowOf(UUID studentId, List<UUID> sectionIds, long xp,
                                    Map<UUID, Integer> nodesBySection, Map<UUID, Integer> completedBySection) {
        int total = 0;
        int done = 0;
        for (UUID sectionId : sectionIds) {
            total += nodesBySection.getOrDefault(sectionId, 0);
            done += completedBySection.getOrDefault(sectionId, 0);
        }
        return new StudentRow(studentId, xp, done, total);
    }

    private Map<UUID, Long> xpByStudent(UUID courseCohortId) {
        Map<UUID, Long> xp = new HashMap<>();
        for (StudentCourseEntity enrollment
                : studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId)) {
            xp.put(enrollment.getStudentId(), enrollment.getTotalXp());
        }
        return xp;
    }

    /**
     * Avance por alumno y unidad: desafíos superados más contenidos leídos.
     * Un nodo CONTENT cuenta solo por su lectura; el completado de un CONTENT
     * no se suma para no duplicarlo si existieran ambas marcas.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return cantidades por alumno y unidad
     */
    private Map<UUID, Map<UUID, Integer>> progressByStudent(UUID courseCohortId) {
        return Stream.concat(
                        completedNodes.countCompletedByStudentAndSection(courseCohortId).stream(),
                        readings.countReadByStudentAndSection(courseCohortId).stream())
                .collect(Collectors.groupingBy(row -> (UUID) row[0],
                        Collectors.toMap(row -> (UUID) row[1], row -> ((Number) row[2]).intValue(), Integer::sum)));
    }

    private static Map<UUID, Integer> toCounts(List<Object[]> rows) {
        Map<UUID, Integer> counts = new HashMap<>();
        for (Object[] row : rows) {
            counts.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }
}
