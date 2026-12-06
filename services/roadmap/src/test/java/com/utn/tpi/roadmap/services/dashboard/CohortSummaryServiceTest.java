package com.utn.tpi.roadmap.services.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.CohortSummaryView;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.NodeRow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.Section;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Verifica estados y agregados anónimos de la cohorte. */
class CohortSummaryServiceTest {
    /** Devuelve NO_DATA cuando una cohorte no tiene movimientos ni actividad. */
    @Test
    void returnsNoDataWithoutHistory() {
        Fixture fixture = new Fixture(5);
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.status()).isEqualTo("NO_DATA");
        assertThat(result.totalEnrolled()).isEqualTo(5);
        assertThat(result.xp()).isNull();
    }

    /** Protege promedios con una muestra menor al mínimo, manteniendo conteos observables. */
    @Test
    void returnsInsufficientSampleWithCountsAndNullAverages() {
        Fixture fixture = new Fixture(4);
        fixture.students.getFirst().setTotalXp(8);
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.status()).isEqualTo("INSUFFICIENT_SAMPLE");
        assertThat(result.xp()).isNull();
        assertThat(result.activeLast7Days()).isNull();
        assertThat(result.nodes().byStatus().completed()).isZero();
    }

    /** Calcula percentiles nearest-rank y XP agregado para una lista conocida. */
    @Test
    void computesNearestRankPercentilesForAvailableSample() {
        Fixture fixture = new Fixture(5);
        for (int index = 0; index < 5; index++) {
            fixture.students.get(index).setTotalXp((index + 1) * 10L);
        }
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.status()).isEqualTo("AVAILABLE");
        assertThat(result.xp().p10()).isEqualTo(10);
        assertThat(result.xp().p90()).isEqualTo(50);
        assertThat(result.xp().median()).isEqualTo(30);
        assertThat(result.xp().total()).isEqualTo(150);
    }

    /** Cuenta las lecturas de CONTENT como nodos completados. */
    @Test
    void countsContentReadingAsCompleted() {
        Fixture fixture = new Fixture(5);
        UUID node = fixture.addNode();
        when(fixture.readings.findDashboardReadings(any(), any()))
                .thenReturn(java.util.Collections.singletonList(new Object[] {fixture.students.getFirst().getStudentId(), node}));
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.nodes().byStatus().completed()).isEqualTo(1);
        assertThat(result.byNode()).containsExactly(new NodeRow(node, 1L, null));
        assertThat(result.status()).isEqualTo("AVAILABLE");
    }

    /** Cuenta las matrículas con recuperación pendiente sin consultar vidas locales. */
    @Test
    void countsRecoveryPendingStudents() {
        Fixture fixture = new Fixture(5);
        fixture.students.getFirst().setRecoveryPending(true);
        fixture.students.get(1).setRecoveryPending(true);
        fixture.students.getFirst().setTotalXp(1);
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.studentsWithoutLives()).isEqualTo(2);
    }

    /** XP reciente activa aunque la cohorte no tenga daily_activity. */
    @Test
    void countsRecentXpMovementAsActiveWithoutDailyActivity() {
        Fixture fixture = new Fixture(5);
        UUID student = fixture.students.getFirst().getStudentId();
        when(fixture.movements.findStudentIdsWithMovementSince(eq(fixture.course), any())).thenReturn(List.of(student));
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.activeLast7Days()).isEqualTo(1);
        assertThat(result.status()).isEqualTo("AVAILABLE");
    }

    /** Aplica la foto de grupos de Courses al filtrar las matrículas. */
    @Test
    void filtersRosterByCommissionMembership() {
        Fixture fixture = new Fixture(5);
        UUID groupId = UUID.randomUUID();
        CourseGroup group = new CourseGroup(groupId, "A");
        fixture.students.getFirst().setTotalXp(5);
        fixture.inCommission(group, Map.of(fixture.students.getFirst().getStudentId(), List.of(group)));
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, groupId);
        assertThat(result.totalEnrolled()).isEqualTo(1);
        assertThat(result.status()).isEqualTo("INSUFFICIENT_SAMPLE");
    }

    /** Una comisión inexistente en Courses produce 404. */
    @Test
    void rejectsMissingCommission() {
        Fixture fixture = new Fixture(5);
        when(fixture.groups.groupsOf(fixture.course)).thenReturn(List.of());
        assertThatThrownBy(() -> fixture.service.summaryOf(fixture.course, UUID.randomUUID()))
                .isInstanceOf(ApiException.class);
    }

    /** Una cohorte con actividad histórica vieja no queda clasificada como vacía. */
    @Test
    void oldActivityOrCompletedDataIsNotNoData() {
        Fixture fixture = new Fixture(5);
        UUID node = fixture.addNode();
        when(fixture.completed.findDashboardCompletions(any(), any()))
                .thenReturn(java.util.Collections.singletonList(new Object[] {fixture.students.getFirst().getStudentId(), node}));
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
        assertThat(result.status()).isEqualTo("AVAILABLE");
    }

    /** Una comisión válida sin alumnos produce una cohorte vacía y no un 404. */
    @Test
    void validEmptyCommissionReturnsNoData() {
        Fixture fixture = new Fixture(5);
        UUID groupId = UUID.randomUUID();
        when(fixture.groups.groupsOf(fixture.course)).thenReturn(List.of(new CourseGroup(groupId, "A")));
        CohortSummaryView result = fixture.service.summaryOf(fixture.course, groupId);
        assertThat(result.totalEnrolled()).isZero();
        assertThat(result.status()).isEqualTo("NO_DATA");
    }

    /** Los datos de alumnos externos a la comisión no vuelven visible una comisión vacía. */
    @Test
    void commissionWithoutActivityReturnsNoDataWhenOnlyOutsideStudentHasData() {
        Fixture fixture = new Fixture(6);
        UUID groupId = UUID.randomUUID();
        CourseGroup group = new CourseGroup(groupId, "A");
        Map<UUID, List<CourseGroup>> memberships = new java.util.HashMap<>();
        fixture.students.subList(0, 5).forEach(student -> memberships.put(student.getStudentId(), List.of(group)));
        StudentCourseEntity outsideStudent = fixture.students.getLast();
        outsideStudent.setTotalXp(900);
        when(fixture.groups.groupsOf(fixture.course)).thenReturn(List.of(group));
        when(fixture.groups.groupsByStudent(fixture.course)).thenReturn(memberships);
        when(fixture.activities.findCohortActivitySince(eq(fixture.course), any()))
                .thenReturn(java.util.Collections.singletonList(
                        new Object[] {outsideStudent.getStudentId(), java.time.LocalDate.parse("2026-05-19")}));
        when(fixture.movements.findStudentIdsWithMovementSince(eq(fixture.course), any()))
                .thenReturn(List.of(outsideStudent.getStudentId()));

        CohortSummaryView result = fixture.service.summaryOf(fixture.course, groupId);

        assertThat(result.totalEnrolled()).isEqualTo(5);
        assertThat(result.status()).isEqualTo("NO_DATA");
        assertThat(result.xp()).isNull();
    }

    /** Con comisión, el avance y by_node se miden sobre las unidades que la comisión ve (T-45.2). */
    @Test
    void commissionMeasuresOnlyItsVisibleUnits() {
        Fixture fixture = new Fixture(5);
        UUID groupId = UUID.randomUUID();
        CourseGroup group = new CourseGroup(groupId, "A");
        UUID courseSectionB = UUID.randomUUID();
        Section general = Section.builder().id(UUID.randomUUID()).build();
        Section otherGroup = Section.builder().id(UUID.randomUUID()).courseSectionId(courseSectionB).build();
        NodeEntity visibleNode = node(general.getId());
        NodeEntity hiddenNode = node(otherGroup.getId());
        when(fixture.nodes.findDashboardNodes(List.of(fixture.roadmap))).thenReturn(List.of(visibleNode, hiddenNode));
        Map<UUID, List<CourseGroup>> memberships = new java.util.HashMap<>();
        fixture.students.forEach(student -> memberships.put(student.getStudentId(), List.of(group)));
        fixture.inCommission(group, memberships);
        fixture.withRoadmapContext(fixture.roadmap, true, new CohortGroupContext(
                List.of(general, otherGroup), memberships, Map.of(courseSectionB,
                        new SectionGroupRestriction(SectionGroupRestriction.Operator.ANY, List.of(UUID.randomUUID())))));
        UUID first = fixture.students.getFirst().getStudentId();
        when(fixture.completed.findDashboardCompletions(any(), any())).thenReturn(List.of(
                new Object[] {first, visibleNode.getId()}, new Object[] {first, hiddenNode.getId()}));

        CohortSummaryView result = fixture.service.summaryOf(fixture.course, groupId);

        assertThat(result.byNode()).extracting(NodeRow::nodeId).containsExactly(visibleNode.getId());
        assertThat(result.nodes().completedPctAverage()).isEqualTo(20.0);
        assertThat(result.nodes().byStatus().completed()).isEqualTo(1L);
    }

    /** Con comisión se miden todos los roadmaps COURSE, no solo el principal. */
    @Test
    void commissionKeepsSecondaryCourseRoadmaps() {
        Fixture fixture = new Fixture(5);
        UUID secondary = UUID.randomUUID();
        CourseGroup group = new CourseGroup(UUID.randomUUID(), "A");
        Section primarySection = Section.builder().id(UUID.randomUUID()).build();
        Section secondarySection = Section.builder().id(UUID.randomUUID()).build();
        NodeEntity primaryNode = node(primarySection.getId());
        NodeEntity secondaryNode = node(secondarySection.getId());
        fixture.withCourseRoadmaps(List.of(fixture.roadmap, secondary), List.of(primaryNode, secondaryNode));
        Map<UUID, List<CourseGroup>> memberships = new java.util.HashMap<>();
        fixture.students.forEach(student -> memberships.put(student.getStudentId(), List.of(group)));
        fixture.inCommission(group, memberships);
        fixture.withRoadmapContext(fixture.roadmap, true,
                new CohortGroupContext(List.of(primarySection), memberships, Map.of()));
        fixture.withRoadmapContext(secondary, true,
                new CohortGroupContext(List.of(secondarySection), memberships, Map.of()));
        when(fixture.completed.findDashboardCompletions(any(), any())).thenReturn(java.util.Collections.singletonList(
                new Object[] {fixture.students.getFirst().getStudentId(), primaryNode.getId()}));

        CohortSummaryView withGroup = fixture.service.summaryOf(fixture.course, group.id());
        CohortSummaryView withoutGroup = fixture.service.summaryOf(fixture.course, null);

        assertThat(withGroup.byNode()).extracting(NodeRow::nodeId)
                .containsExactly(primaryNode.getId(), secondaryNode.getId());
        assertThat(withGroup.nodes().completedPctAverage()).isEqualTo(10.0)
                .isEqualTo(withoutGroup.nodes().completedPctAverage());
    }

    /** Un roadmap asignado a otra comisión no entra en la vista de esta (HU-61). */
    @Test
    void commissionSkipsRoadmapOfAnotherCommission() {
        Fixture fixture = new Fixture(5);
        UUID otherRoadmap = UUID.randomUUID();
        CourseGroup group = new CourseGroup(UUID.randomUUID(), "A");
        Section primarySection = Section.builder().id(UUID.randomUUID()).build();
        Section otherSection = Section.builder().id(UUID.randomUUID()).build();
        NodeEntity primaryNode = node(primarySection.getId());
        NodeEntity otherNode = node(otherSection.getId());
        fixture.withCourseRoadmaps(List.of(fixture.roadmap, otherRoadmap), List.of(primaryNode, otherNode));
        Map<UUID, List<CourseGroup>> memberships = new java.util.HashMap<>();
        fixture.students.forEach(student -> memberships.put(student.getStudentId(), List.of(group)));
        fixture.inCommission(group, memberships);
        fixture.withRoadmapContext(fixture.roadmap, true,
                new CohortGroupContext(List.of(primarySection), memberships, Map.of()));
        fixture.withRoadmapContext(otherRoadmap, false,
                new CohortGroupContext(List.of(otherSection), memberships, Map.of()));
        when(fixture.completed.findDashboardCompletions(any(), any())).thenReturn(java.util.Collections.singletonList(
                new Object[] {fixture.students.getFirst().getStudentId(), primaryNode.getId()}));

        CohortSummaryView result = fixture.service.summaryOf(fixture.course, group.id());

        assertThat(result.byNode()).extracting(NodeRow::nodeId).containsExactly(primaryNode.getId());
        assertThat(result.nodes().completedPctAverage()).isEqualTo(20.0);
    }

    /** Una unidad oculta, o con un ancestro oculto, no aporta al resumen sin comisión. */
    @Test
    void hiddenSectionsDoNotContributeToTheCohortSummary() {
        Fixture fixture = new Fixture(5);
        fixture.students.getFirst().setTotalXp(10);
        SectionEntity hiddenRoot = section(false, null);
        SectionEntity hiddenParent = section(false, null);
        SectionEntity visibleChild = section(true, hiddenParent);
        SectionEntity visibleRoot = section(true, null);
        NodeEntity hiddenNode = node(hiddenRoot);
        NodeEntity childNode = node(visibleChild);
        NodeEntity visibleNode = node(visibleRoot);
        when(fixture.nodes.findDashboardNodes(List.of(fixture.roadmap)))
                .thenReturn(List.of(hiddenNode, childNode, visibleNode));

        CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);

        assertThat(result.byNode()).extracting(NodeRow::nodeId).containsExactly(visibleNode.getId());
        assertThat(result.nodes().byStatus().completed()).isZero();
        assertThat(result.nodes().completedPctAverage()).isZero();
    }

    /** Unidad de prueba con visibilidad y padre opcionales.
     * @param visible si el alumno la ve
     * @param parent unidad que la contiene, o null
     * @return la unidad
     */
    private static SectionEntity section(boolean visible, SectionEntity parent) {
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setVisible(visible);
        section.setParentSection(parent);
        return section;
    }

    /** Nodo del resumen dentro de una unidad.
     * @param sectionId unidad del nodo
     * @return el nodo
     */
    private static NodeEntity node(UUID sectionId) {
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", sectionId);
        return node(section);
    }

    /** Nodo del resumen dentro de la unidad indicada.
     * @param section unidad del nodo
     * @return el nodo
     */
    private static NodeEntity node(SectionEntity section) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        return node;
    }

    /** El JSON no filtra identidades aunque haya datos por nodo. */
    @Test
    void summaryJsonUsesSnakeCaseAndContainsNoStudentIdentity() throws Exception {
        CohortSummaryView view = new CohortSummaryView(UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH,
                "AVAILABLE", 5, 3, null, null, null, null, null, List.of(new NodeRow(UUID.randomUUID(), 2L, null)));
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(view);
        assertThat(json).contains("course_id", "generated_at", "total_enrolled", "by_node", "node_id");
        assertThat(json).doesNotContain("student_id");
    }

    /** Crea dependencias aisladas y una cohorte con la muestra indicada. */
    private static final class Fixture {
        private final UUID course = UUID.randomUUID();
        private final UUID roadmap = UUID.randomUUID();
        private final RoadmapResolver roadmaps = mock(RoadmapResolver.class);
        private final XpScopeService xpScopes = mock(XpScopeService.class);
        private final StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        private final NodeRepository nodes = mock(NodeRepository.class);
        private final CompletedNodeRepository completed = mock(CompletedNodeRepository.class);
        private final ContentReadingRepository readings = mock(ContentReadingRepository.class);
        private final DailyActivityRepository activities = mock(DailyActivityRepository.class);
        private final XpMovementRepository movements = mock(XpMovementRepository.class);
        private final GroupUnitsService groupUnits = mock(GroupUnitsService.class);
        private final StreakService streaks = mock(StreakService.class);
        private final CourseGroupsClient groups = mock(CourseGroupsClient.class);
        private final RoadmapRepository roadmapRepository = mock(RoadmapRepository.class);
        private final RoadmapVisibilityService visibility = mock(RoadmapVisibilityService.class);
        private final List<StudentCourseEntity> students;
        private final List<RoadmapEntity> roadmapEntities = new java.util.ArrayList<>();
        private final CohortSummaryService service;

        /** Inicializa el escenario determinista.
         * @param count cantidad de matrículas
         */
        private Fixture(int count) {
            students = java.util.stream.IntStream.range(0, count).mapToObj(ignored -> {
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
            when(nodes.findDashboardNodes(List.of(roadmap))).thenReturn(List.of());
            when(activities.findCohortActivitySince(eq(course), any())).thenReturn(List.of());
            when(movements.findStudentIdsWithMovementSince(eq(course), any())).thenReturn(List.of());
            service = new CohortSummaryService(roadmaps, xpScopes, enrollments, nodes, completed, readings,
                    activities, movements, groupUnits, streaks, new DashboardProperties(5), groups,
                    Clock.fixed(Instant.parse("2026-05-20T12:00:00Z"), ZoneOffset.UTC), roadmapRepository, visibility,
                    mock(CohortPeriodStatsService.class));
        }

        /** Los alumnos indicados son de la comisión.
         * @param group comisión
         * @param memberships comisiones por alumno
         */
        private void inCommission(CourseGroup group, Map<UUID, List<CourseGroup>> memberships) {
            when(groups.groupsOf(course)).thenReturn(List.of(group));
            when(groups.groupsByStudent(course)).thenReturn(memberships);
        }

        /** Roadmaps COURSE de la cohorte y sus nodos.
         * @param roadmapIds roadmaps
         * @param courseNodes nodos del resumen
         */
        private void withCourseRoadmaps(List<UUID> roadmapIds, List<NodeEntity> courseNodes) {
            when(xpScopes.cohortXpOf(XpScope.ofCourse(course)))
                    .thenReturn(new XpScopeService.CohortXp(XpScope.ofCourse(course), roadmapIds, Map.of()));
            when(nodes.findDashboardNodes(roadmapIds)).thenReturn(courseNodes);
        }

        /** Foto de comisiones de un roadmap y si la comisión lo ve.
         * @param roadmapId roadmap
         * @param visible si entra en la vista de la comisión
         * @param context foto de comisiones del roadmap
         */
        private void withRoadmapContext(UUID roadmapId, boolean visible, CohortGroupContext context) {
            RoadmapEntity entity = new RoadmapEntity();
            ReflectionTestUtils.setField(entity, "id", roadmapId);
            entity.setCourseCohortId(course);
            roadmapEntities.add(entity);
            when(roadmapRepository.findWithGroupsByCourseCohortId(course)).thenReturn(List.copyOf(roadmapEntities));
            when(visibility.visibleToGroup(eq(entity), any())).thenReturn(visible);
            when(groupUnits.contextOf(RoadmapRef.of(entity))).thenReturn(context);
        }

        /** Incluye un nodo visible en el roadmap.
         * @return id del nodo
         */
        private UUID addNode() {
            SectionEntity section = new SectionEntity();
            ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
            NodeEntity node = new NodeEntity();
            UUID id = UUID.randomUUID();
            ReflectionTestUtils.setField(node, "id", id);
            node.setSection(section);
            when(nodes.findDashboardNodes(List.of(roadmap))).thenReturn(List.of(node));
            return id;
        }
    }
}
