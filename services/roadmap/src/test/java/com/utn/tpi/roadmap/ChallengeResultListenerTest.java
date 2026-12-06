package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.events.outbox.OutboxEventEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteEditor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.support.Acknowledgment;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU3-T03.2: Tests de integración del listener de eventos con el schema real
 * del Motor de Desafíos en challenges.events, con el contrato de cierre vigente.
 */
@SuppressWarnings("PMD.CommentSize")
@SpringBootTest
class ChallengeResultListenerTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private PrerequisiteService prerequisiteService;

    @Autowired
    private SectionPrerequisiteEditor sectionPrerequisiteEditor;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private com.utn.tpi.roadmap.repositories.NodeRepository nodes;

    @Autowired
    private MessageSource messageSource;

    private RoadmapEventListener listener;

    /** Confirmación manual: en tests directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private UUID challengeId;

    private UUID nodeId;

    private UUID nextNodeId;

    @BeforeEach
    void setUp() {
        listener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        challengeId = UUID.randomUUID();
        SectionResponse section = graphService.createSection(course, new SectionRequest("Intro", 1));
        nodeId = graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"n1",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        nextNodeId = graphService.createNode(section.id(),
                new NodeRequest(NodeType.THEORETICAL_CHALLENGE,"n2",2,UUID.randomUUID(),false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        addPrerequisite(nextNodeId, nodeId);
        enroll(student);
    }

    @Test
    void challengeCompletedApprovedRecordsXpAndUnlocksNextNode() {
        UUID eventId = UUID.randomUUID();
        listener.onChallengeClosureEvent(completedJson(eventId, course, student, challengeId, 250, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\""), ack);

        assertEquals(1, movementCount(student));

        assertEquals(1, movementCount(student));
        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, nodeId));
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(250, state.getTotalXp());
        assertTrue(prerequisiteService.isSatisfied(nextNodeId, student));
    }

    @Test
    void challengeCompletedPersistsCrossUnitEntryCause() {
        UUID requiredUnit = graphService.createSection(course, new SectionRequest("Required", 3)).id();
        UUID leafChallenge = UUID.randomUUID();
        UUID leaf = graphService.createNode(requiredUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "leaf", 1, leafChallenge, true,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null)).id();
        graphService.createNode(requiredUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "unit remainder", 2, UUID.randomUUID(), true,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null));
        UUID targetUnit = graphService.createSection(course, new SectionRequest("Locked", 4)).id();
        UUID targetChallenge = UUID.randomUUID();
        UUID target = graphService.createNode(targetUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "target", 1, targetChallenge, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null)).id();
        UUID siblingChallenge = UUID.randomUUID();
        graphService.createNode(targetUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "sibling", 2, siblingChallenge, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null));
        sectionPrerequisiteEditor.replacePrerequisites(targetUnit, java.util.Set.of(requiredUnit));
        addPrerequisite(target, leaf);
        String leafEvent = completedJson(UUID.randomUUID(), course, student, leafChallenge, 10, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");
        listener.onChallengeClosureEvent(leafEvent, ack);
        listener.onChallengeClosureEvent(completedJson(UUID.randomUUID(), course, student, targetChallenge, 10,
                false, "APPROVED", "\"2026-09-24T12:00:00Z\""), ack);

        assertTrue(completedNodes.findByStudentIdAndNodeId(student, target).orElseThrow()
                .isEnteredViaCrossUnitException());
    }

    @Test
    void challengeCompletedWithOpenUnitDoesNotPersistCrossUnitException() {
        UUID requiredUnit = graphService.createSection(course, new SectionRequest("Open prerequisite", 3)).id();
        UUID leafChallenge = UUID.randomUUID();
        UUID leaf = graphService.createNode(requiredUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "open leaf", 1, leafChallenge, true,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null)).id();
        UUID targetUnit = graphService.createSection(course, new SectionRequest("Open target", 4)).id();
        UUID targetChallenge = UUID.randomUUID();
        UUID target = graphService.createNode(targetUnit,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "open target", 1, targetChallenge, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null)).id();
        addPrerequisite(target, leaf);
        listener.onChallengeClosureEvent(completedJson(UUID.randomUUID(), course, student, leafChallenge, 10,
                false, "APPROVED", "\"2026-09-24T12:00:00Z\""), ack);
        listener.onChallengeClosureEvent(completedJson(UUID.randomUUID(), course, student, targetChallenge, 10,
                false, "APPROVED", "\"2026-09-24T12:00:00Z\""), ack);

        assertFalse(completedNodes.findByStudentIdAndNodeId(student, target).orElseThrow()
                .isEnteredViaCrossUnitException());
    }

    @Test
    void challengeCompletedDisapprovedRecordsMovementWithoutCompletedNode() {
        UUID eventId = UUID.randomUUID();
        listener.onChallengeClosureEvent(completedJson(eventId, course, student, challengeId, 50, true, "DISAPPROVE",
                "\"2026-09-24T12:00:00Z\""), ack);

        assertEquals(1, movementCount(student));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, nodeId));
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(50, state.getTotalXp());
        assertFalse(prerequisiteService.isSatisfied(nextNodeId, student));
    }

    @Test
    void duplicateEventIdInsertsOnlyOneMovement() {
        UUID eventId = UUID.randomUUID();
        String json = completedJson(eventId, course, student, challengeId, 250, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");

        listener.onChallengeClosureEvent(json, ack);
        listener.onChallengeClosureEvent(json, ack);

        assertEquals(1, movementCount(student));
    }

    @Test
    void concurrentDuplicateEventIdInsertsOnlyOneMovement() throws Exception {
        UUID eventId = UUID.randomUUID();
        String json = completedJson(eventId, course, student, challengeId, 250, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier start = new CyclicBarrier(threads);
        try {
            Future<?>[] futures = new Future<?>[threads];
            for (int i = 0; i < threads; i++) {
                futures[i] = pool.submit(() -> {
                    start.await();
                    OrganizationContext.withOrganization(TestOrganization.ID, () -> listener.onChallengeClosureEvent(json, ack));
                    return null;
                });
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }

        assertEquals(1, movementCount(student));
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(250, state.getTotalXp());
    }

    @Test
    void duplicateEventIdLeavesLedgerAndTotalXpConsistent() {
        UUID eventId = UUID.randomUUID();
        String json = completedJson(eventId, course, student, challengeId, 250, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");

        listener.onChallengeClosureEvent(json, ack);
        listener.onChallengeClosureEvent(json, ack);

        long ledger = movements.findAll().stream()
                .filter(movement -> student.equals(movement.getStudentId()))
                .mapToLong(XpMovementEntity::getXp)
                .sum();
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(ledger, state.getTotalXp());
    }

    @Test
    void concurrentDistinctEventsSumXpWithoutLostUpdate() throws Exception {
        UUID challengeA = UUID.randomUUID();
        UUID challengeB = UUID.randomUUID();
        SectionResponse section = graphService.createSection(course, new SectionRequest("Concurrencia", 3));
        graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"a",1,challengeA,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"b",2,challengeB,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        String eventA = completedJson(UUID.randomUUID(), course, student, challengeA, 250, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");
        String eventB = completedJson(UUID.randomUUID(), course, student, challengeB, 500, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");

        runConcurrently(eventA, eventB);

        assertEquals(2, movementCount(student));
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(750, state.getTotalXp());
    }

    private void runConcurrently(String... messages) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(messages.length);
        CyclicBarrier start = new CyclicBarrier(messages.length);
        try {
            Future<?>[] futures = new Future<?>[messages.length];
            for (int i = 0; i < messages.length; i++) {
                String message = messages[i];
                futures[i] = pool.submit(() -> {
                    start.await();
                    OrganizationContext.withOrganization(TestOrganization.ID,
                            () -> listener.onChallengeClosureEvent(message, ack));
                    return null;
                });
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void studentNotEnrolledIsNonRetryableAndLeavesNoTrace() {
        UUID otherStudent = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        ChallengeResult result = new ChallengeResult(course, otherStudent, challengeId, 250, true);

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(eventId, result));
        assertFalse(movements.existsByEventId(eventId));
        assertTrue(studentCourses.findByCourseCohortIdAndStudentId(course, otherStudent).isEmpty());
    }

    @Test
    void challengeIdWithZeroNodesIsNonRetryable() {
        UUID eventId = UUID.randomUUID();
        UUID unknownChallenge = UUID.randomUUID();
        ChallengeResult result = new ChallengeResult(course, student, unknownChallenge, 250, true);

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(eventId, result));
        assertFalse(movements.existsByEventId(eventId));
    }

    @Test
    void secondApprovedResultOnPassedNodeStoresZeroXpWithoutRepeatingCompletion() {
        repeatOnPassedNode(true, 95);
    }

    @Test
    void failedResultOnPassedNodeStoresZeroXpWithoutRepeatingCompletion() {
        repeatOnPassedNode(false, 30);
    }

    /**
     * Aprueba el nodo con nota 60 y lo repite (#270): el movimiento queda con
     * su nota, XP 0 y la marca de repetición, sin otro completado ni XP.
     */
    private void repeatOnPassedNode(boolean passed, int score) {
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challengeId, 250, false, true, nodeId, 60, null));
        long totalXp = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp();

        UUID retryEvent = UUID.randomUUID();
        progressService.recordResult(retryEvent,
                new ChallengeResult(course, student, challengeId, 300, false, passed, nodeId, score, null));

        XpMovementEntity movement = movements.findAll().stream()
                .filter(item -> retryEvent.equals(item.getEventId())).findFirst().orElseThrow();
        assertEquals(0, movement.getXp());
        assertEquals(Integer.valueOf(score), movement.getScore());
        assertTrue(movement.isPostPassRepeat());
        // El ranking por notas sigue con la nota del aprobado, no con la repetición.
        Object[] average = movements.findAverageBestScoresByStudent(List.of(movement.getRoadmapId())).stream()
                .filter(row -> student.toString().equals(row[0])).findFirst().orElseThrow();
        assertEquals(60.0, ((Number) average[1]).doubleValue(), 0.001);
        assertEquals(1, completedNodes.findAll().stream()
                .filter(item -> student.equals(item.getStudentId()) && nodeId.equals(item.getNodeId()))
                .map(CompletedNodeEntity::getId).count());
        assertEquals(1, outboxEvents.findAll().stream()
                .filter(item -> course.equals(item.getCourseCohortId())
                        && "NODE_COMPLETED".equals(item.getEventType())).count());
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(totalXp, state.getTotalXp());
    }

    @Test
    void challengeIdWithTwoNodesInSameCourseIsNonRetryable() {
        SectionResponse section = graphService.createSection(course, new SectionRequest("DupSection", 4));
        graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"dupNode",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));

        UUID eventId = UUID.randomUUID();
        ChallengeResult result = new ChallengeResult(course, student, challengeId, 250, true);

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(eventId, result));
        assertFalse(movements.existsByEventId(eventId));
    }

    private long movementCount(UUID studentId) {
        return movements.findByStudentIdAndCourseCohortId(studentId, course, Pageable.unpaged()).getTotalElements();
    }

    private void addPrerequisite(UUID node, UUID prerequisiteNode) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(node);
        edge.setPrerequisiteNodeId(prerequisiteNode);
        prerequisites.save(edge);
    }

    private void enroll(UUID studentId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    /** El cierre que marca ide_tutorial llega hasta la insignia de bienvenida, sin XP, y el comun no la da. */
    @Test
    void closureFlaggedAsIdeTutorialAwardsTheWelcomeBadgeAndNormalOnesDoNot() {
        UUID tutorialBadge = UUID.fromString("b0d6e000-0000-4000-8000-000000000016");
        String normal = completedJson(UUID.randomUUID(), course, student, challengeId, 0, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"");
        listener.onChallengeClosureEvent(normal, ack);
        assertEquals(0, jdbcAwards(tutorialBadge));

        String tutorial = completedJson(UUID.randomUUID(), course, student, nextChallengeId(), 0, false, "APPROVED",
                "\"2026-09-24T12:00:00Z\"").replace("\"resources\"", "\"ide_tutorial\": true, \"resources\"");
        listener.onChallengeClosureEvent(tutorial, ack);

        assertEquals(1, jdbcAwards(tutorialBadge));
        assertEquals(0L, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp());
    }

    private UUID nextChallengeId() {
        return nodes.findById(nextNodeId).orElseThrow().getChallengeId();
    }

    private int jdbcAwards(UUID badgeId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM badge_award WHERE badge_id = ? AND student_id = ? "
                + "AND course_cohort_id = ?", Integer.class, badgeId, student, course);
    }

    /** Construye el cierre vigente con XP calculado por el Motor, sin derivarlo de la dificultad. */
    private String completedJson(UUID eventId, UUID courseId, UUID studentId, UUID challenge,
                                 long xp, boolean subtractLive, String status, String completedAtRaw) {
        return """
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "organization_id": "%s",
                  "timestamp": "2026-09-24T12:00:00Z", "producer": "tema-03-challenges-service",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "challenge_id": "%s",
                    "resources": {"xp": %d, "subtract_live": %s},
                    "result": {"status": "%s", "score": 85, "attempt_number": 1, "completed_at": %s}
                  }
                }
                """.formatted(eventId, TestOrganization.ID, UUID.randomUUID(), studentId, courseId, challenge, xp, subtractLive, status, completedAtRaw);
    }
}
