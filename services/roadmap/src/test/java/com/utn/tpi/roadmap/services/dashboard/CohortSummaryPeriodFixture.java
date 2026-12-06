package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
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
import com.utn.tpi.roadmap.services.groups.GroupUnitsService;
import com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Cohorte de prueba para el resumen con período (#355): repositorios simulados y un
 * CohortPeriodStatsService real, para probar el servicio con el período sin base de datos.
 */
final class CohortSummaryPeriodFixture {
    /** Octubre de 2026, el período de los escenarios. */
    static final SummaryPeriod OCTOBER = new SummaryPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
    /** Instante dentro de octubre. */
    static final Instant MID_OCTOBER = Instant.parse("2026-10-15T12:00:00Z");

    final UUID course = UUID.randomUUID();
    final UUID roadmap = UUID.randomUUID();
    final RoadmapResolver roadmaps = mock(RoadmapResolver.class);
    final XpScopeService xpScopes = mock(XpScopeService.class);
    final StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
    final NodeRepository nodes = mock(NodeRepository.class);
    final CompletedNodeRepository completed = mock(CompletedNodeRepository.class);
    final ContentReadingRepository readings = mock(ContentReadingRepository.class);
    final DailyActivityRepository activities = mock(DailyActivityRepository.class);
    final XpMovementRepository movements = mock(XpMovementRepository.class);
    final CourseGroupsClient groups = mock(CourseGroupsClient.class);
    final List<StudentCourseEntity> students;
    final List<NodeEntity> courseNodes = new ArrayList<>();
    final CohortSummaryService service;

    /** Cohorte con la cantidad de alumnos indicada y XP acumulada en cero.
     * @param count matrículas activas
     */
    CohortSummaryPeriodFixture(int count) {
        students = IntStream.range(0, count).mapToObj(ignored -> {
            StudentCourseEntity student = new StudentCourseEntity();
            student.setCourseCohortId(course);
            student.setStudentId(UUID.randomUUID());
            student.setActive(true);
            student.setTotalXp(0);
            return student;
        }).toList();
        when(roadmaps.ofCourse(course)).thenReturn(RoadmapRef.primaryOf(course, roadmap));
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course)).thenReturn(students);
        when(xpScopes.cohortXpOf(XpScope.ofCourse(course)))
                .thenReturn(new XpScopeService.CohortXp(XpScope.ofCourse(course), List.of(roadmap), Map.of()));
        when(nodes.findDashboardNodes(List.of(roadmap))).thenReturn(courseNodes);
        when(activities.findCohortActivitySince(eq(course), any())).thenReturn(List.of());
        when(movements.findStudentIdsWithMovementSince(eq(course), any())).thenReturn(List.of());
        when(movements.findCourseMovementsBetween(eq(course), any(), any())).thenReturn(List.of());
        when(completed.findDashboardCompletionsBetween(any(), any(), any(), any())).thenReturn(List.of());
        when(readings.findDashboardReadingsBetween(any(), any(), any(), any())).thenReturn(List.of());
        CohortPeriodStatsService periodStats = new CohortPeriodStatsService(movements, completed, readings);
        service = new CohortSummaryService(roadmaps, xpScopes, enrollments, nodes, completed, readings,
                activities, movements, mock(GroupUnitsService.class), mock(StreakService.class),
                new DashboardProperties(5), groups, Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), ZoneOffset.UTC),
                mock(RoadmapRepository.class), mock(RoadmapVisibilityService.class), periodStats);
    }

    /** Alumno por posición.
     * @param index posición en la matrícula
     * @return id del alumno
     */
    UUID student(int index) {
        return students.get(index).getStudentId();
    }

    /** Fija la XP acumulada de cada alumno, en orden.
     * @param xp XP total por alumno
     */
    void totalXp(long... xp) {
        for (int index = 0; index < xp.length; index++) {
            students.get(index).setTotalXp(xp[index]);
        }
    }

    /** Movimientos de XP de octubre, como filas de findCourseMovementsBetween.
     * @param rows pares alumno y XP
     */
    void octoberMovements(Object[]... rows) {
        List<Object[]> result = new ArrayList<>();
        for (Object[] row : rows) {
            result.add(new Object[] {row[0], MID_OCTOBER, row[1]});
        }
        when(movements.findCourseMovementsBetween(course, OCTOBER.start(), OCTOBER.end())).thenReturn(result);
    }

    /** Agrega un nodo visible al resumen.
     * @return id del nodo
     */
    UUID addNode() {
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        NodeEntity node = new NodeEntity();
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(node, "id", id);
        node.setSection(section);
        courseNodes.add(node);
        return id;
    }

    /** Completados históricos (sin rango), como filas de findDashboardCompletions.
     * @param rows pares alumno y nodo
     */
    void completedEver(Object[]... rows) {
        when(completed.findDashboardCompletions(any(), any())).thenReturn(new ArrayList<>(List.of(rows)));
    }

    /** Completados dentro de octubre.
     * @param rows pares alumno y nodo
     */
    void completedInOctober(Object[]... rows) {
        when(completed.findDashboardCompletionsBetween(any(), any(), eq(OCTOBER.start()), eq(OCTOBER.end())))
                .thenReturn(new ArrayList<>(List.of(rows)));
    }

    /** Los alumnos indicados pertenecen a la comisión.
     * @param group comisión
     * @param memberships comisiones por alumno
     */
    void inCommission(CourseGroup group, Map<UUID, List<CourseGroup>> memberships) {
        when(groups.groupsOf(course)).thenReturn(List.of(group));
        when(groups.groupsByStudent(course)).thenReturn(memberships);
    }

    /** Arma una fila de dos columnas.
     * @param first primera columna
     * @param second segunda columna
     * @return fila
     */
    static Object[] row(Object first, Object second) {
        return new Object[] {first, second};
    }
}
