package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.CohortSummaryView;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.NodeRow;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.NodeStatus;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.Nodes;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.StreakStats;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.SummaryPeriodView;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.XpStats;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.StreakService;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import com.utn.tpi.roadmap.services.groups.CohortGroupContext;
import com.utn.tpi.roadmap.services.groups.GroupUnitsService;
import com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Calcula estadísticas anónimas de una cohorte. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortSummaryService {
    /** Historial leído para calcular la racha actual. */
    private static final int STREAK_HISTORY_DAYS = 400;
    /** Días anteriores incluidos en la ventana móvil de siete días. */
    private static final int ACTIVITY_LOOKBACK_DAYS = 6;
    /** Conversión de fracción de avance a porcentaje. */
    private static final double PERCENT = 100.0;
    /** Cuantil inferior expuesto. */
    private static final double P10_QUANTILE = 0.1;
    /** Cuantil superior expuesto. */
    private static final double P90_QUANTILE = 0.9;
    /** Factor para redondear a un decimal. */
    private static final double DECIMAL_SCALE = 10.0;
    /** Resuelve el roadmap principal del curso. */
    private final RoadmapResolver roadmaps;
    /** Determina los roadmaps COURSE que participan en el resumen. */
    private final XpScopeService xpScopes;
    /** Matrículas activas y sus agregados locales. */
    private final StudentCourseRepository enrollments;
    /** Nodos disponibles del alcance. */
    private final NodeRepository nodes;
    /** Completados de nodos no CONTENT. */
    private final CompletedNodeRepository completed;
    /** Lecturas que completan nodos CONTENT. */
    private final ContentReadingRepository readings;
    /** Actividad diaria de la cohorte. */
    private final DailyActivityRepository activities;
    /** Movimientos de XP del curso. */
    private final XpMovementRepository movements;
    /** Foto de comisiones por alumno. */
    private final GroupUnitsService groupUnits;
    /** Cálculo común de racha actual. */
    private final StreakService streaks;
    /** Muestra mínima configurable. */
    private final DashboardProperties properties;
    /** Grupos existentes de Courses. */
    private final CourseGroupsClient groups;
    /** Reloj para generar marcas y derivar la fecha local. */
    private final Clock clock;
    /** Roadmaps de la cohorte con sus comisiones (HU-61). */
    private final RoadmapRepository roadmapRepository;
    /** Regla de qué roadmaps ve una comisión (HU-61). */
    private final RoadmapVisibilityService visibility;
    /** Métricas acotadas al período pedido (#355). */
    private final CohortPeriodStatsService periodStats;

    /** Resume actividad, XP, progreso y rachas sin exponer identidades.
     * @param courseCohortId cohorte consultada
     * @param groupId comisión opcional
     * @return resumen agregado anónimo
     */
    @Transactional(readOnly = true)
    public CohortSummaryView summaryOf(UUID courseCohortId, UUID groupId) {
        return summarize(courseCohortId, groupId, null);
    }

    /** Resumen acotado a un período: la XP y los completados por nodo cuentan sólo lo
     * ocurrido en el rango; el resto de los campos son la foto actual (#355).
     * @param courseCohortId cohorte consultada
     * @param groupId comisión opcional
     * @param period rango pedido; null es el acumulado
     * @return resumen agregado anónimo
     */
    @Transactional(readOnly = true)
    public CohortSummaryView summaryOf(UUID courseCohortId, UUID groupId, SummaryPeriod period) {
        CohortSummaryView view = summarize(courseCohortId, groupId, period);
        return period == null ? view : view.withPeriod(new SummaryPeriodView(period.from(), period.to()));
    }

    /** Calcula el resumen; ver {@link #summaryOf(UUID, UUID, SummaryPeriod)}.
     * @param courseCohortId cohorte consultada
     * @param groupId comisión opcional
     * @param period rango pedido; null es el acumulado
     * @return resumen sin el período informado
     */
    private CohortSummaryView summarize(UUID courseCohortId, UUID groupId, SummaryPeriod period) {
        RoadmapRef ref = roadmaps.ofCourse(courseCohortId);
        UUID roadmapId = ref.requireRoadmapId();
        List<StudentCourseEntity> roster = enrollments
                .findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId);
        List<UUID> roadmapIds = xpScopes.cohortXpOf(XpScope.ofCourse(courseCohortId)).roadmapIds();
        List<CohortGroupContext> contexts = groupId == null ? null
                : groupContextsOf(courseCohortId, groupId, roadmapIds);
        if (contexts != null) {
            Map<UUID, List<CourseGroup>> memberships = groups.groupsByStudent(courseCohortId);
            roster = roster.stream().filter(enrollment -> memberships
                    .getOrDefault(enrollment.getStudentId(), List.of()).stream()
                    .anyMatch(group -> group.id().equals(groupId))).toList();
        }
        List<UUID> ids = roster.stream().map(StudentCourseEntity::getStudentId).toList();
        Set<UUID> idSet = new HashSet<>(ids);
        List<NodeEntity> available = roadmapIds.isEmpty() ? List.of() : nodes.findDashboardNodes(roadmapIds);
        Map<UUID, Set<UUID>> visible = contexts == null ? null
                : visibleNodesByStudent(contexts, groupId, ids, available);
        available = onlyVisibleSections(available);
        available = visibleOnly(available, visible);
        Map<UUID, Set<UUID>> doneByStudent = completionsOf(ids, available, visible);
        long completedTotal = doneByStudent.values().stream().mapToLong(Set::size).sum();
        Map<UUID, Set<UUID>> doneInScope = period == null ? doneByStudent
                : periodCompletionsOf(ids, available, visible, period);
        Map<UUID, Long> doneByNode = new HashMap<>();
        doneInScope.values().forEach(done -> done.forEach(id -> doneByNode.merge(id, 1L, Long::sum)));
        List<NodeRow> byNode = available.stream().map(node -> new NodeRow(node.getId(),
                doneByNode.getOrDefault(node.getId(), 0L), null)).toList();
        NodeStatus status = new NodeStatus(doneByNode.values().stream().mapToLong(Long::longValue).sum(),
                null, null);
        LocalDate today = LocalDate.now(clock.withZone(StudentZone.ID));
        // ponytail: cohortes grandes: calcular racha en SQL o limitar días.
        List<Object[]> activityRows = activities.findCohortActivitySince(courseCohortId,
                today.minusDays(STREAK_HISTORY_DAYS));
        List<UUID> xpStudents = movements.findStudentIdsWithMovementSince(courseCohortId,
                today.minusDays(ACTIVITY_LOOKBACK_DAYS).atStartOfDay(StudentZone.ID).toInstant());
        Set<UUID> activeIds = new HashSet<>(xpStudents);
        activityRows.stream().filter(row -> !((LocalDate) row[1]).isBefore(today.minusDays(ACTIVITY_LOOKBACK_DAYS)))
                .map(row -> (UUID) row[0]).forEach(activeIds::add);
        activeIds.retainAll(idSet);
        boolean hasData = !activeIds.isEmpty() || completedTotal > 0
                || roster.stream().anyMatch(student -> student.getTotalXp() > 0)
                || activityRows.stream().anyMatch(row -> idSet.contains(row[0]));
        if (ids.isEmpty() || !hasData) {
            return noData(courseCohortId, roadmapId, ids.size());
        }
        if (ids.size() < properties.minSample()) {
            return insufficientSample(courseCohortId, roadmapId, roster, ids.size(), status, byNode);
        }
        List<Long> xp = period == null
                ? roster.stream().map(StudentCourseEntity::getTotalXp).sorted().toList()
                : periodStats.xpEarnedBy(courseCohortId, ids, period);
        long totalXp = xp.stream().mapToLong(Long::longValue).sum();
        Map<UUID, Set<LocalDate>> days = new HashMap<>();
        for (Object[] row : activityRows) {
            UUID student = (UUID) row[0];
            if (idSet.contains(student)) {
                addDay(days, student, (LocalDate) row[1]);
            }
        }
        XpStats xpStats = xpStats(xp, totalXp, ids.size());
        Nodes nodeStats = nodeStats(ids, available, visible, doneByStudent, status);
        StreakStats streakStats = streakStats(ids, roster, days, today);
        int recoveryPending = (int) roster.stream().filter(StudentCourseEntity::isRecoveryPending).count();
        return new CohortSummaryView(courseCohortId, roadmapId, Instant.now(clock), "AVAILABLE", ids.size(),
                activeIds.size(), xpStats, nodeStats, streakStats, recoveryPending, null, byNode);
    }

    /** Deja los nodos que ve al menos un alumno de la comisión.
     * @param available nodos del resumen
     * @param visible nodos que ve cada alumno en la comisión; null sin comisión
     * @return los nodos del resumen
     */
    private static List<NodeEntity> visibleOnly(List<NodeEntity> available, Map<UUID, Set<UUID>> visible) {
        if (visible == null) {
            return available;
        }
        Set<UUID> anyVisible = new HashSet<>();
        visible.values().forEach(anyVisible::addAll);
        return available.stream().filter(node -> anyVisible.contains(node.getId())).toList();
    }

    /** Deja solo nodos de unidades visibles para el alumno, incluida su cadena
     * de ancestros. Una unidad oculta no aporta al resumen de la cohorte.
     * @param available nodos del resumen
     * @return los nodos de unidades visibles
     */
    private static List<NodeEntity> onlyVisibleSections(List<NodeEntity> available) {
        return available.stream().filter(node -> node.getSection().isVisibleToStudent()).toList();
    }

    /** Nodos completados o leídos por alumno; con comisión, solo los que ve.
     * @param ids alumnos de la población
     * @param available nodos del resumen
     * @param visible nodos que ve cada alumno en la comisión; null sin comisión
     * @return completados por alumno
     */
    private Map<UUID, Set<UUID>> completionsOf(List<UUID> ids, List<NodeEntity> available,
            Map<UUID, Set<UUID>> visible) {
        Map<UUID, Set<UUID>> doneByStudent = new HashMap<>();
        if (ids.isEmpty() || available.isEmpty()) {
            return doneByStudent;
        }
        List<UUID> nodeIds = available.stream().map(NodeEntity::getId).toList();
        completed.findDashboardCompletions(nodeIds, ids).forEach(row -> add(doneByStudent, row));
        readings.findDashboardReadings(nodeIds, ids).forEach(row -> add(doneByStudent, row));
        if (visible != null) {
            doneByStudent.forEach((id, done) -> done.retainAll(visible.getOrDefault(id, Set.of())));
        }
        return doneByStudent;
    }

    /** Completados dentro del período; con comisión, sólo los nodos que ve cada alumno.
     * @param ids alumnos de la población
     * @param available nodos del resumen
     * @param visible nodos que ve cada alumno en la comisión; null sin comisión
     * @param period rango pedido
     * @return completados del período por alumno
     */
    private Map<UUID, Set<UUID>> periodCompletionsOf(List<UUID> ids, List<NodeEntity> available,
            Map<UUID, Set<UUID>> visible, SummaryPeriod period) {
        List<UUID> nodeIds = available.stream().map(NodeEntity::getId).toList();
        Map<UUID, Set<UUID>> done = periodStats.completionsBetween(nodeIds, ids, period);
        if (visible != null) {
            done.forEach((id, doneNodes) -> doneNodes.retainAll(visible.getOrDefault(id, Set.of())));
        }
        return done;
    }

    /** Construye la respuesta vacía sin repetir argumentos nulos posicionales.
     * @param courseCohortId cohorte consultada
     * @param roadmapId roadmap principal
     * @param enrolled matrículas de la población filtrada
     * @return vista sin datos
     */
    private CohortSummaryView noData(UUID courseCohortId, UUID roadmapId, int enrolled) {
        return new CohortSummaryView(courseCohortId, roadmapId, Instant.now(clock), "NO_DATA", enrolled,
                null, null, null, null, null, null, null);
    }

    /** Construye la respuesta de muestra insuficiente, omitiendo métricas sensibles.
     * @param courseCohortId cohorte consultada
     * @param roadmapId roadmap principal
     * @param roster matrículas de la población filtrada
     * @param enrolled matrículas activas
     * @param status conteos de nodos
     * @param byNode agregados por nodo
     * @return vista de muestra insuficiente
     */
    private CohortSummaryView insufficientSample(UUID courseCohortId, UUID roadmapId,
            List<StudentCourseEntity> roster, int enrolled, NodeStatus status, List<NodeRow> byNode) {
        int recoveryPending = (int) roster.stream().filter(StudentCourseEntity::isRecoveryPending).count();
        return new CohortSummaryView(courseCohortId, roadmapId, Instant.now(clock), "INSUFFICIENT_SAMPLE", enrolled,
                null, null, new Nodes(null, status), null, recoveryPending, null, byNode);
    }

    /** Calcula XP agregado para una población con muestra suficiente.
     * @param xp XP individual ordenada
     * @param totalXp XP total
     * @param enrolled alumnos incluidos
     * @return estadísticas de XP
     */
    private static XpStats xpStats(List<Long> xp, long totalXp, int enrolled) {
        return new XpStats(totalXp, round((double) totalXp / enrolled), median(xp),
                percentile(xp, P10_QUANTILE), percentile(xp, P90_QUANTILE));
    }

    /** Calcula avance porcentual promedio de los nodos disponibles.
     * @param ids alumnos de la población
     * @param available nodos visibles en el roadmap
     * @param visible nodos que ve cada alumno en la comisión; null sin comisión
     * @param doneByStudent completados por alumno
     * @param status conteos de nodos
     * @return estadísticas de nodos; el promedio es null si nadie ve nodos
     */
    private static Nodes nodeStats(List<UUID> ids, List<NodeEntity> available, Map<UUID, Set<UUID>> visible,
            Map<UUID, Set<UUID>> doneByStudent, NodeStatus status) {
        OptionalDouble average = ids.stream()
                .filter(id -> totalOf(id, available, visible) > 0)
                .mapToDouble(id -> PERCENT * doneByStudent.getOrDefault(id, Set.of()).size()
                        / totalOf(id, available, visible))
                .average();
        return new Nodes(average.isPresent() ? round(average.getAsDouble()) : null, status);
    }

    /** Nodos sobre los que se mide el avance de un alumno.
     * @param id alumno
     * @param available nodos del resumen
     * @param visible nodos que ve cada alumno en la comisión; null sin comisión
     * @return cantidad de nodos
     */
    private static int totalOf(UUID id, List<NodeEntity> available, Map<UUID, Set<UUID>> visible) {
        return visible == null ? available.size() : visible.getOrDefault(id, Set.of()).size();
    }

    /** Calcula las rachas actuales promedio y máxima histórica.
     * @param ids alumnos de la población
     * @param roster matrículas filtradas
     * @param days días activos por alumno
     * @param today fecha actual de StudentZone
     * @return estadísticas de rachas
     */
    private StreakStats streakStats(List<UUID> ids, List<StudentCourseEntity> roster,
            Map<UUID, Set<LocalDate>> days, LocalDate today) {
        double average = ids.stream()
                .mapToInt(id -> streaks.currentOf(days.getOrDefault(id, Set.of()), today)).average().orElse(0);
        int max = roster.stream().mapToInt(StudentCourseEntity::getMaxStreak).max().orElse(0);
        return new StreakStats(round(average), max);
    }

    /** Fotos de comisiones de los roadmaps del resumen que ve la comisión (HU-61);
     * verifica que la comisión sea de la cohorte.
     * @param courseCohortId cohorte consultada
     * @param groupId comisión solicitada
     * @param roadmapIds roadmaps COURSE del resumen
     * @return una foto por roadmap visible
     */
    private List<CohortGroupContext> groupContextsOf(UUID courseCohortId, UUID groupId, List<UUID> roadmapIds) {
        if (groups.groupsOf(courseCohortId).stream().noneMatch(group -> group.id().equals(groupId))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "group.not-found", groupId);
        }
        // ponytail: una consulta a Courses por roadmap; agrupar si una cohorte tiene muchos roadmaps.
        return roadmapRepository.findWithGroupsByCourseCohortId(courseCohortId).stream()
                .filter(roadmap -> roadmapIds.contains(roadmap.getId()))
                .filter(roadmap -> visibility.visibleToGroup(roadmap, groupId))
                .map(roadmap -> groupUnits.contextOf(RoadmapRef.of(roadmap)))
                .toList();
    }

    /** Nodos que ve cada alumno en la vista de la comisión: los de sus unidades
     * visibles en cada roadmap, igual que el avance por comisión (T-45.2).
     * @param contexts fotos de comisiones, una por roadmap visible
     * @param groupId comisión solicitada
     * @param ids alumnos de la comisión
     * @param available nodos del resumen
     * @return nodos visibles por alumno
     */
    private static Map<UUID, Set<UUID>> visibleNodesByStudent(List<CohortGroupContext> contexts, UUID groupId,
            List<UUID> ids, List<NodeEntity> available) {
        Map<UUID, Set<UUID>> visible = new HashMap<>();
        for (UUID id : ids) {
            Set<UUID> sections = contexts.stream()
                    .flatMap(context -> context.unitsOf(id).groups().stream())
                    .filter(units -> units.group().id().equals(groupId))
                    .flatMap(units -> units.sectionIds().stream())
                    .collect(Collectors.toSet());
            visible.put(id, available.stream().filter(node -> sections.contains(node.getSection().getId()))
                    .map(NodeEntity::getId).collect(Collectors.toSet()));
        }
        return visible;
    }
    /** Agrega una relación alumno-nodo al mapa de completados.
     * @param target destino
     * @param row fila de alumno y nodo
     */
    private static void add(Map<UUID, Set<UUID>> target, Object... row) {
        target.computeIfAbsent((UUID) row[0], ignored -> new HashSet<>()).add((UUID) row[1]);
    }
    /** Agrega un día al historial de actividad del estudiante.
     * @param days días agrupados por alumno
     * @param studentId estudiante
     * @param day fecha de actividad
     */
    private static void addDay(Map<UUID, Set<LocalDate>> days, UUID studentId, LocalDate day) {
        days.computeIfAbsent(studentId, ignored -> new HashSet<>()).add(day);
    }
    /** Calcula un cuantil con nearest-rank.
     * @param sorted valores ordenados
     * @param p fracción del cuantil
     * @return valor nearest-rank
     */
    private static long percentile(List<Long> sorted, double p) {
        return sorted.get(Math.max(0, (int) Math.ceil(p * sorted.size()) - 1));
    }
    /** Calcula la mediana aritmética de valores ordenados.
     * @param sorted valores ordenados
     * @return mediana o null si no hay valores
     */
    private static Double median(List<Long> sorted) {
        int middle = sorted.size() / 2;
        if (sorted.isEmpty()) {
            return null;
        }
        return sorted.size() % 2 == 1 ? (double) sorted.get(middle)
                : (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
    }
    /** Redondea a un decimal.
     * @param value valor original
     * @return valor redondeado
     */
    private static double round(double value) {
        return Math.round(value * DECIMAL_SCALE) / DECIMAL_SCALE;
    }
}
