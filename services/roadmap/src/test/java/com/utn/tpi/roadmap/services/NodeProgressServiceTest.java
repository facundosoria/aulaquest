package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.dtos.ProgressDtos.StudentProgress;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.StreakService;
import com.utn.tpi.roadmap.services.XpScopeService;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU-14, T-14.1: motivo de bloqueo por nodo en el progreso general, y su
 * coincidencia con {@link GateService} para los mismos datos.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NodeProgressServiceTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private StudentCourseRepository studentCourses;

    @Mock
    private CompletedNodeRepository completedNodes;

    @Mock
    private ContentReadingRepository contentReadings;

    @Mock
    private NodeRepository nodes;

    @Mock
    private PrerequisiteService prerequisites;

    @Mock
    private SectionReadingProgressService readingProgress;

    @Mock
    private SectionPrerequisiteService sectionPrerequisites;

    @Mock
    private InventoryClient inventory;

    @Mock
    private CourseCohortSyncService enrollments;

    @Mock
    private StreakService streaks;

    @Mock
    private RuleReads ruleReads;

    @Mock
    private XpMovementRepository movements;

    private final CourseRestrictionsClient restrictions = mock(CourseRestrictionsClient.class);

    private final CourseGroupsClient groups = mock(CourseGroupsClient.class);

    private final StudentExceptionReader exceptions = mock(StudentExceptionReader.class);

    private NodeProgressService progress;

    private GateService gate;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    /** Roadmap principal del curso. */
    private final UUID roadmapId = UUID.randomUUID();

    /** Roadmap que resolvió la ruta por curso. */
    private final RoadmapRef primary = RoadmapRef.primaryOf(course, roadmapId);

    private RoadmapEntity roadmap;

    private SectionEntity section;

    @BeforeEach
    void setUp() {
        GateEvaluator evaluator = new GateEvaluator(prerequisites, sectionPrerequisites);
        when(enrollments.pullCohortEnrollments(any(), any())).thenReturn(Set.of());
        EnrollmentResolver resolver = new EnrollmentResolver(studentCourses, enrollments);
        XpScopeService xpScopes = new XpScopeService(roadmaps, movements);
        NodeProgressHealthReader healthReader = new NodeProgressHealthReader(roadmaps, completedNodes,
                contentReadings, xpScopes, streaks);
        GroupAccessService groupAccess = new GroupAccessService(groups, restrictions,
                new CourseRestrictionsProperties("http://gateway",
                        "/api/course/course-sections/{courseSectionId}/restrictions",
                        "/api/course/course-activities/{courseActivityId}/restrictions",
                        Duration.ofSeconds(2), null, null, ClientMode.STUB,
                        "America/Argentina/Buenos_Aires"));
        TransactionTemplate transactions = new TransactionTemplate(mock(PlatformTransactionManager.class));
        progress = new NodeProgressService(roadmaps, resolver, completedNodes, contentReadings,
                movements, evaluator, inventory, studentCourses, streaks,
                xpScopes, healthReader, ruleReads,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(FreeAttemptResolver.class), new ProgressAccessReader(roadmaps, groupAccess, transactions), exceptions);
        lenient().when(streaks.view(any(), any())).thenReturn(new StreakService.StreakView(0, 0));
        // Clientes de Courses sin restricciones: el control por comisión siempre deja pasar.
        gate = new GateService(nodes, evaluator, inventory,
                groupAccess,
                resolver,
                new ChallengeParameterResolver(),
                mock(EffectiveCourseParameterService.class),
                mock(CourseAiPolicyClient.class),
                mock(PlatformTransactionManager.class),
                mock(RecoveryChallengeResolver.class),
                mock(ChallengeTypeResolver.class),
                mock(FreeAttemptResolver.class),
                mock(StudentNodeExceptionRepository.class),
                mock(NodeAttemptStartRecorder.class),
                mock(ChallengePublicationService.class));
        roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", roadmapId);
        roadmap.setCourseCohortId(course);
        section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        roadmap.getSections().add(section);
        lenient().when(sectionPrerequisites.isSatisfied(any(), any())).thenReturn(true);
        // The batch path asks the overload that already knows the result facts. Mirror the
        // production rule: a node with a result is satisfied without consulting its rule,
        // while a node without one still answers through the two-argument stub of each test.
        lenient().when(prerequisites.isSatisfied(any(), any(), anyBoolean()))
                .thenAnswer(invocation -> Boolean.TRUE.equals(invocation.getArgument(2))
                        || prerequisites.isSatisfied(invocation.getArgument(0), invocation.getArgument(1)));
        lenient().when(prerequisites.gapOf(any(), any(), anyBoolean()))
                .thenAnswer(invocation -> Boolean.TRUE.equals(invocation.getArgument(2))
                        ? Optional.empty()
                        : prerequisites.gapOf(invocation.getArgument(0), invocation.getArgument(1)));
    }

    @Test
    @DisplayName("prerrequisito pendiente: locked + prerequisite_pending")
    void progressFor_should_blockWithPrerequisitePending_when_prerequisiteIsMissing() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        assertBlocked(node, NodeBlockReason.PREREQUISITE_PENDING);
    }

    @Test
    @DisplayName("un intento cerrado del lote mantiene el nodo abierto aunque la regla no se cumpla")
    void progressFor_shouldKeepNodeAvailable_when_onlyAFailedAttemptExists() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(movements.findNodeIdsByStudentIdAndNodeIdIn(eq(student), any()))
                .thenReturn(List.of(node.getId()));
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        NodeProgressView view = onlyView();

        assertEquals(NodeStatus.ENABLED, view.status());
        assertNull(view.blockReason());
        verify(prerequisites).isSatisfied(node.getId(), student, true);
        verify(movements).findNodeIdsByStudentIdAndNodeIdIn(student, List.of(node.getId()));
    }

    @Test
    @DisplayName("sin resultado en el lote, el prerrequisito se sigue consultando")
    void progressFor_shouldAskThePrerequisite_when_thereIsNoResult() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        assertBlocked(node, NodeBlockReason.PREREQUISITE_PENDING);
        verify(prerequisites).isSatisfied(node.getId(), student, false);
    }

    @Test
    @DisplayName("la lectura obligatoria no bloquea desafíos sin prerequisitos pendientes")
    void progressFor_should_allowChallenge_when_mandatoryReadingIsMissing() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(false);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);

        NodeProgressView view = onlyView();

        assertEquals(NodeStatus.ENABLED, view.status());
        assertNull(view.blockReason());
    }

    @Test
    @DisplayName("sin vidas libres: locked + no_lives")
    void progressFor_should_blockWithNoLives_when_noFreeLives() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(0);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);

        assertBlocked(node, NodeBlockReason.NO_LIVES);
    }

    @Test
    @DisplayName("nodo no disponible: locked + node_unavailable, sin 403")
    void progressFor_should_blockWithNodeUnavailable_when_nodeIsSwitchedOff() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        node.setAvailable(false);
        givenEnrolledStudent(2);

        assertBlocked(node, NodeBlockReason.NODE_UNAVAILABLE);
    }

    @Test
    @DisplayName("curso archivado: locked + course_archived")
    void progressFor_should_blockWithCourseArchived_when_roadmapIsArchived() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        roadmap.setArchived(true);
        givenEnrolledStudent(2);

        assertBlocked(node, NodeBlockReason.COURSE_ARCHIVED);
    }

    @Test
    @DisplayName("no matriculado: progress rechaza con 403 y el gate responde not_enrolled")
    void progressFor_should_reject_when_studentIsNotEnrolled() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        when(roadmaps.findById(roadmapId)).thenReturn(Optional.of(roadmap));
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student)).thenReturn(Optional.empty());
        when(nodes.findById(node.getId())).thenReturn(Optional.of(node));

        assertThrows(ApiException.class, () -> progress.progressFor(primary, student));
        assertEquals(GateReason.NOT_ENROLLED, gate.evaluate(course, node.getId(), student).reason());
        assertEquals(NodeBlockReason.NOT_ENROLLED, NodeBlockReason.from(GateReason.NOT_ENROLLED));
    }

    @Test
    @DisplayName("nodo habilitado: enabled y blockReason null")
    void progressFor_should_beEnabledWithoutReason_when_nothingBlocks() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);

        NodeProgressView view = onlyView();

        assertEquals(NodeStatus.ENABLED, view.status());
        assertNull(view.blockReason());
    }

    @Test
    @DisplayName("nodo completado: completed y blockReason null aunque no queden vidas")
    void progressFor_should_beCompletedWithoutReason_when_nodeWasPassed() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(0);
        when(completedNodes.findNodeIdsByStudentIdAndNodeIdIn(eq(student), any()))
                .thenReturn(List.of(node.getId()));

        NodeProgressView view = onlyView();

        assertEquals(NodeStatus.COMPLETED, view.status());
        assertNull(view.blockReason());
    }

    @Test
    @DisplayName("contenido: completed si ya lo leyó; si no, solo depende del prerrequisito")
    void progressFor_should_followReadingRules_when_nodeIsContent() {
        NodeEntity content = node(NodeType.CONTENT, LivesPolicy.STANDARD);
        givenEnrolledStudent(0);
        when(contentReadings.findNodeIdsByStudentIdAndNodeIdIn(eq(student), any()))
                .thenReturn(List.of())
                .thenReturn(List.of(content.getId()));
        when(prerequisites.isSatisfied(content.getId(), student)).thenReturn(true);

        assertEquals(NodeStatus.ENABLED, onlyView().status());

        assertEquals(NodeStatus.COMPLETED, onlyView().status());
    }

    @Test
    @DisplayName("progreso: las consultas batch se acotan estrictamente a los nodos del roadmap y no cargan ajenos")
    void progressFor_should_scopeBatchQueriesToRoadmapNodesOnly() {
        NodeEntity roadmapNode = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(1);

        when(completedNodes.findNodeIdsByStudentIdAndNodeIdIn(eq(student), any()))
                .thenReturn(List.of(roadmapNode.getId()));
        when(contentReadings.findNodeIdsByStudentIdAndNodeIdIn(eq(student), any()))
                .thenReturn(List.of());

        StudentProgress result = progress.progressFor(primary, student);

        // Verifica que las consultas por lote se acotaron al nodo del roadmap
        verify(completedNodes).findNodeIdsByStudentIdAndNodeIdIn(eq(student), eq(List.of(roadmapNode.getId())));
        verify(contentReadings).findNodeIdsByStudentIdAndNodeIdIn(eq(student), eq(List.of(roadmapNode.getId())));
        verify(completedNodes, never()).findNodeIdsByStudentId(any());
        verify(sectionPrerequisites, times(1)).isSatisfied(section.getId(), student);

        assertEquals(1, result.nodes().size());
        assertEquals(roadmapNode.getId(), result.nodes().get(0).nodeId());
        assertEquals(NodeStatus.COMPLETED, result.nodes().get(0).status());
    }

    @Test
    @DisplayName("Inventario se consulta una sola vez para todos los nodos")
    void progressFor_should_callInventoryOnce_when_manyNodesNeedLives() {
        challenge(LivesPolicy.STANDARD);
        challenge(LivesPolicy.STANDARD);
        challenge(LivesPolicy.RECOVERY);
        givenEnrolledStudent(0);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(any(), any())).thenReturn(true);

        List<NodeProgressView> views = progress.progressFor(primary, student).nodes();

        assertEquals(Arrays.asList(NodeBlockReason.NO_LIVES, NodeBlockReason.NO_LIVES, null),
                views.stream().map(NodeProgressView::blockReason).toList());
        verify(inventory, times(1)).fetchLives(course, student);
    }

    @Test
    @DisplayName("progreso: cuenta la recuperación solo mientras la inscripción tiene una recuperación pendiente")
    void progressFor_shouldCountRecoveryOnlyWhileRecoveryIsPending() {
        NodeEntity recovery = challenge(LivesPolicy.RECOVERY);
        StudentCourseEntity enrollment = givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(recovery.getId(), student)).thenReturn(true);

        NodeProgressView waiting = onlyView();

        assertEquals(NodeStatus.LOCKED, waiting.status());
        assertEquals(NodeBlockReason.LIVES_AVAILABLE, waiting.blockReason());
        assertFalse(waiting.completionCountable());

        givenLives(0);
        enrollment.setRecoveryPending(true);

        NodeProgressView available = onlyView();

        assertEquals(NodeStatus.ENABLED, available.status());
        assertTrue(available.completionCountable());
    }

    @Test
    @DisplayName("progreso y salud cuentan igual una recuperación pendiente bloqueada por un prerrequisito")
    void progressAndHealth_shouldAgree_whenPendingRecoveryIsLockedByAPrerequisite() {
        NodeEntity recovery = challenge(LivesPolicy.RECOVERY);
        StudentCourseEntity enrollment = givenEnrolledStudent(0);
        enrollment.setRecoveryPending(true);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(recovery.getId(), student)).thenReturn(false);

        NodeProgressView view = onlyView();
        NodeProgressService.HealthSummary health = progress.healthSummary(primary, student, null, true);

        assertEquals(NodeStatus.LOCKED, view.status());
        assertTrue(view.completionCountable());
        assertEquals(1, health.totalNodes());
    }

    @Test
    @DisplayName("progreso y salud dejan afuera la recuperación sin recuperación pendiente, aun con cero vidas")
    void progressAndHealth_shouldAgree_whenLivesAreZeroButNoRecoveryIsPending() {
        NodeEntity recovery = challenge(LivesPolicy.RECOVERY);
        givenEnrolledStudent(0);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(recovery.getId(), student)).thenReturn(true);

        NodeProgressView view = onlyView();
        NodeProgressService.HealthSummary health = progress.healthSummary(primary, student, null, true);

        assertFalse(view.completionCountable());
        assertEquals(0, health.totalNodes());
    }

    @Test
    @DisplayName("el evaluador no consulta vidas para un desafío LLM")
    void evaluate_should_notAskInventory_when_nodeIsLlm() {
        NodeEntity llm = challenge(LivesPolicy.LLM);
        GateEvaluator evaluator = new GateEvaluator(prerequisites, sectionPrerequisites);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(llm.getId(), student)).thenReturn(true);
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> {
            throw new AssertionError("no debía consultar Inventario");
        });

        assertEquals(GateEvaluation.allowed(llm.getChallengeId(),
                AttemptType.of(llm.getType(), llm.getLivesPolicy()), llm.isMandatory(), course, false),
                evaluator.evaluate(llm, student, context));
        verify(inventory, never()).fetchLives(any(), any());
    }

    @Test
    @DisplayName("consistencia: el motivo de progress coincide con el del gate para los mismos datos")
    void progressReason_should_matchGateReason_when_sameData() {
        NodeEntity node = challenge(LivesPolicy.STANDARD);
        when(nodes.findById(node.getId())).thenReturn(Optional.of(node));
        givenEnrolledStudent(0);
        for (boolean archived : new boolean[] {true, false}) {
            for (boolean read : new boolean[] {true, false}) {
                for (boolean prerequisite : new boolean[] {true, false}) {
                    for (int lives : new int[] {0, 2}) {
                        roadmap.setArchived(archived);
                        givenLives(lives);
                        givenReadingComplete(read);
                        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(prerequisite);

                        GateEvaluation expected = gate.evaluate(course, node.getId(), student);
                        NodeBlockReason actual = onlyView().blockReason();

                        assertEquals(expected.eligible() ? null : NodeBlockReason.from(expected.reason()), actual,
                                "archived=" + archived + " read=" + read + " prereq=" + prerequisite
                                        + " lives=" + lives);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("el alumno no ve ni cuenta los nodos de una unidad oculta (T-36.3); el docente sí")
    void progressForStudentView_should_leaveOutHiddenUnits() {
        NodeEntity shown = challenge(LivesPolicy.STANDARD);
        SectionEntity hidden = new SectionEntity();
        ReflectionTestUtils.setField(hidden, "id", UUID.randomUUID());
        hidden.setRoadmap(roadmap);
        hidden.setVisible(false);
        roadmap.getSections().add(hidden);
        NodeEntity hiddenNode = new NodeEntity();
        ReflectionTestUtils.setField(hiddenNode, "id", UUID.randomUUID());
        hiddenNode.setSection(hidden);
        hiddenNode.setType(NodeType.PRACTICAL_CHALLENGE);
        hiddenNode.setLivesPolicy(LivesPolicy.STANDARD);
        hidden.getNodes().add(hiddenNode);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(prerequisites.isSatisfied(any(), any())).thenReturn(true);

        assertEquals(List.of(shown.getId()), nodeIds(progress.progressForStudentView(primary, student, null)));
        // Aunque su comisión incluya la unidad oculta, el alumno tampoco la recibe.
        assertEquals(List.of(), nodeIds(progress.progressForStudentView(primary, student, Set.of(hidden.getId()))));
        assertEquals(List.of(shown.getId(), hiddenNode.getId()), nodeIds(progress.progressFor(primary, student)));
    }

    @Test
    void progressAndGateAgreeOnCoursesDateRestriction() {
        NodeEntity activity = challenge(LivesPolicy.STANDARD);
        UUID courseSection = UUID.randomUUID();
        section.setCourseSectionId(courseSection);
        givenEnrolledStudent(2);
        when(nodes.findById(activity.getId())).thenReturn(Optional.of(activity));
        when(prerequisites.isSatisfied(activity.getId(), student)).thenReturn(true);
        SectionGroupRestriction future = new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(LocalDateTime.now().plusDays(5), null)));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSection, future));

        assertEquals(GateReason.DATE_RESTRICTED, gate.evaluate(course, activity.getId(), student).reason());
        assertBlocked(activity, NodeBlockReason.DATE_RESTRICTED);
    }

    @Test
    void completedNodeStaysCompletedOutsideCoursesWindow() {
        NodeEntity activity = challenge(LivesPolicy.STANDARD);
        UUID courseSection = UUID.randomUUID();
        section.setCourseSectionId(courseSection);
        givenEnrolledStudent(2);
        SectionGroupRestriction closed = new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(null, LocalDateTime.now().minusDays(5))));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSection, closed));
        when(completedNodes.findNodeIdsByStudentIdAndNodeIdIn(student, List.of(activity.getId())))
                .thenReturn(List.of(activity.getId()));

        assertEquals(NodeStatus.COMPLETED, onlyView().status());
    }

    @Test
    void coursesDateRestrictionAlsoBlocksContentReadingProgress() {
        NodeEntity content = node(NodeType.CONTENT, LivesPolicy.STANDARD);
        UUID courseSection = UUID.randomUUID();
        section.setCourseSectionId(courseSection);
        givenEnrolledStudent(2);
        SectionGroupRestriction future = new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(LocalDateTime.now().plusDays(5), null)));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSection, future));

        assertBlocked(content, NodeBlockReason.DATE_RESTRICTED);
    }

    @Test
    void individualExtensionReopensProgressAndRevocationRestoresTheLocalWindow() {
        NodeEntity activity = challenge(LivesPolicy.STANDARD);
        activity.setAvailableUntil(java.time.Instant.now().minusSeconds(3600));
        givenEnrolledStudent(2);
        when(prerequisites.isSatisfied(activity.getId(), student)).thenReturn(true);
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder()
                .nodeId(activity.getId()).studentId(student).courseCohortId(course)
                .availableUntil(java.time.Instant.now().plusSeconds(3600)).build();
        when(exceptions.forNodes(course, student, List.of(activity.getId())))
                .thenReturn(Map.of(activity.getId(), exception), Map.of());

        assertEquals(NodeStatus.ENABLED, onlyView().status());
        assertBlocked(activity, NodeBlockReason.DATE_RESTRICTED);
    }

    @Test
    void expiredIndividualExceptionDoesNotReopenProgress() {
        NodeEntity activity = challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        StudentNodeExceptionEntity expired = StudentNodeExceptionEntity.builder()
                .nodeId(activity.getId()).availableUntil(java.time.Instant.now().minusSeconds(3600)).build();
        when(exceptions.forNodes(course, student, List.of(activity.getId())))
                .thenReturn(Map.of(activity.getId(), expired));
        assertBlocked(activity, NodeBlockReason.DATE_RESTRICTED);
    }

    private static List<UUID> nodeIds(StudentProgress studentProgress) {
        return studentProgress.nodes().stream().map(NodeProgressView::nodeId).toList();
    }

    private void assertBlocked(NodeEntity node, NodeBlockReason reason) {
        NodeProgressView view = onlyView();
        assertEquals(node.getId(), view.nodeId());
        assertEquals(NodeStatus.LOCKED, view.status());
        assertEquals(reason, view.blockReason());
    }

    @Test
    @DisplayName("racha: siempre delega en el cálculo")
    void progressStreak_shouldIncludeStreak() {
        challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(streaks.view(student, course)).thenReturn(new StreakService.StreakView(2, 5));

        StudentProgress response = progress.progressFor(primary, student);

        assertEquals(2, response.currentStreak());
        assertEquals(5, response.maxStreak());
    }

    @Test
    @DisplayName("racha: un alumno sin actividad muestra cero real")
    void progressStreak_shouldExposeRealZeroWithoutActivity() {
        challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(streaks.view(student, course)).thenReturn(new StreakService.StreakView(0, 0));

        StudentProgress response = progress.progressFor(primary, student);

        assertEquals(0, response.currentStreak());
        assertEquals(0, response.maxStreak());
        verify(streaks).view(student, course);
    }

    @Test
    @DisplayName("racha: una racha vencida conserva el máximo histórico real")
    void progressStreak_shouldKeepHistoricalMaximumAfterStreakExpires() {
        challenge(LivesPolicy.STANDARD);
        givenEnrolledStudent(2);
        givenReadingComplete(true);
        when(streaks.view(student, course)).thenReturn(new StreakService.StreakView(0, 12));

        StudentProgress response = progress.progressFor(primary, student);

        assertEquals(0, response.currentStreak());
        assertEquals(12, response.maxStreak());
        verify(streaks).view(student, course);
    }

    @Test
    @DisplayName("health summary counts completed nodes without consulting Accounting or the Gate")
    void healthSummary_shouldCountProgressWithoutInventory() {
        givenEnrolledStudent(2);
        Set<UUID> completed = new java.util.HashSet<>();
        for (int index = 0; index < 10; index++) {
            NodeEntity node = challenge(LivesPolicy.STANDARD);
            if (index < 3) {
                completed.add(node.getId());
            }
        }
        when(completedNodes.existsByStudentIdAndNodeId(org.mockito.ArgumentMatchers.eq(student), any()))
                .thenAnswer(invocation -> completed.contains(invocation.getArgument(1)));

        NodeProgressService.HealthSummary summary = progress.healthSummary(primary, student, null, true);

        assertEquals(3, summary.completedNodes());
        assertEquals(10, summary.totalNodes());
        assertEquals(0, summary.xpTotal());
        assertEquals(0, summary.streak().current());
        assertEquals(0, summary.streak().max());
        verify(inventory, never()).fetchLives(course, student);
    }

    @Test
    @DisplayName("health summary excludes unit boundary nodes from progress totals")
    void healthSummary_shouldExcludeStartAndEndFromProgressTotals() {
        givenEnrolledStudent(2);
        node(NodeType.START, LivesPolicy.STANDARD);
        NodeEntity activity = challenge(LivesPolicy.STANDARD);
        node(NodeType.END, LivesPolicy.STANDARD);
        when(completedNodes.existsByStudentIdAndNodeId(student, activity.getId())).thenReturn(true);

        NodeProgressService.HealthSummary summary = progress.healthSummary(primary, student, null, true);

        assertEquals(1, summary.completedNodes());
        assertEquals(1, summary.totalNodes());
    }

    @Test
    @DisplayName("health summary counts a recovery only while the enrollment needs recovery")
    void healthSummary_shouldCountRecoveryOnlyWhenPending() {
        StudentCourseEntity enrollment = givenEnrolledStudent(0);
        challenge(LivesPolicy.RECOVERY);

        NodeProgressService.HealthSummary waiting = progress.healthSummary(primary, student, null, true);
        enrollment.setRecoveryPending(true);
        NodeProgressService.HealthSummary active = progress.healthSummary(primary, student, null, true);

        assertEquals(0, waiting.totalNodes());
        assertEquals(1, active.totalNodes());
    }

    @Test
    @DisplayName("health summary with only unit boundaries has no progress denominator")
    void healthSummary_shouldReturnZeroTotalsForBoundaryOnlySection() {
        givenEnrolledStudent(2);
        node(NodeType.START, LivesPolicy.STANDARD);
        node(NodeType.END, LivesPolicy.STANDARD);

        NodeProgressService.HealthSummary summary = progress.healthSummary(primary, student, null, true);

        assertEquals(0, summary.completedNodes());
        assertEquals(0, summary.totalNodes());
    }

    private NodeProgressView onlyView() {
        List<NodeProgressView> views = progress.progressFor(primary, student).nodes();
        assertEquals(1, views.size());
        return views.get(0);
    }

    private NodeEntity challenge(LivesPolicy policy) {
        return node(NodeType.PRACTICAL_CHALLENGE, policy);
    }

    private NodeEntity node(NodeType type, LivesPolicy policy) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setType(type);
        node.setLivesPolicy(policy);
        section.getNodes().add(node);
        return node;
    }

    private StudentCourseEntity givenEnrolledStudent(int currentLives) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        when(roadmaps.findById(roadmapId)).thenReturn(Optional.of(roadmap));
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student)).thenReturn(Optional.of(state));
        givenLives(currentLives);
        return state;
    }

    private void givenLives(int currentLives) {
        when(inventory.fetchLives(course, student))
                .thenReturn(new StudentLives(course, student, currentLives, 0));
    }

    private void givenReadingComplete(boolean complete) {
        when(readingProgress.progressFor(any(), any()))
                .thenReturn(SectionReadingProgress.builder().mandatoryTotal(1).readCount(complete ? 1 : 0).build());
    }
}
