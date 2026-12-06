package com.utn.tpi.roadmap.events.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NodeCompletedPayload;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Pruebas de integración para la emisión de eventos de outbox (T-01.12.5).
 */
@SpringBootTest
class OutboxEmissionTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @MockitoSpyBean
    private PrerequisiteService prerequisiteService;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID course;

    private UUID student;

    private SectionResponse section;

    @BeforeEach
    void setUp() {
        course = UUID.randomUUID();
        student = UUID.randomUUID();
        section = graphService.createSection(course, new SectionRequest("Outbox Section", 1));
        enroll();
    }

    @AfterEach
    void tearDown() {
        Mockito.reset(prerequisiteService);
    }

    @Test
    void approvedResultWithTwoSuccessorsEnqueuesCompletedAndUnlockedEvents() {
        UUID first = newNode(1);
        UUID target1 = newNode(2);
        UUID target2 = newNode(3);
        addPrerequisite(target1, first);
        addPrerequisite(target2, first);

        record(UUID.randomUUID(), first, true);

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(3, events.size());

        List<OutboxEventEntity> completedEvents = events.stream()
                .filter(e -> OutboxService.NODE_COMPLETED.equals(e.getEventType()))
                .toList();
        assertEquals(1, completedEvents.size());
        OutboxEventEntity completed = completedEvents.get(0);
        assertEquals(OutboxService.AGGREGATE_NODE, completed.getAggregateType());
        assertEquals(first, completed.getAggregateId());
        assertEquals(course, completed.getCourseCohortId());
        assertEquals(student.toString(), completed.getMessageKey());
        assertEquals(OutboxStatus.PENDING, completed.getStatus());

        List<OutboxEventEntity> unlockedEvents = events.stream()
                .filter(e -> OutboxService.NODE_UNLOCKED.equals(e.getEventType()))
                .toList();
        assertEquals(2, unlockedEvents.size());
        Set<UUID> unlockedIds = unlockedEvents.stream()
                .map(OutboxEventEntity::getAggregateId)
                .collect(Collectors.toSet());
        assertTrue(unlockedIds.contains(target1));
        assertTrue(unlockedIds.contains(target2));

        for (OutboxEventEntity unlocked : unlockedEvents) {
            assertEquals(OutboxService.AGGREGATE_NODE, unlocked.getAggregateType());
            assertEquals(course, unlocked.getCourseCohortId());
            assertEquals(student.toString(), unlocked.getMessageKey());
            assertEquals(OutboxStatus.PENDING, unlocked.getStatus());
        }
    }

    @Test
    void payloadContainsSixEnvelopeFieldsAndCorrectContent() throws Exception {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);
        UUID challengeId = nodes.findById(first).orElseThrow().getChallengeId();

        record(UUID.randomUUID(), first, true);

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(2, events.size());

        for (OutboxEventEntity event : events) {
            JsonNode root = objectMapper.readTree(event.getPayload());
            assertTrue(root.hasNonNull("event_id"));
            assertTrue(root.hasNonNull("event_type"));
            assertEquals(1, root.get("event_version").asInt());
            assertTrue(root.get("timestamp").isTextual(), "timestamp ISO 8601 como string (contrato del bus)");
            assertEquals("tema-10-roadmap-service", root.get("producer").asText());
            assertTrue(root.hasNonNull("payload"));

            JsonNode payload = root.get("payload");
            assertEquals(course.toString(), payload.get("course_id").asText());
            assertEquals(student.toString(), payload.get("student_id").asText());

            if (OutboxService.NODE_COMPLETED.equals(event.getEventType())) {
                assertEquals(first.toString(), payload.get("node_id").asText());
                assertEquals(challengeId.toString(), payload.get("challenge_id").asText());
                assertEquals(section.id().toString(), payload.get("section_id").asText());
            } else if (OutboxService.NODE_UNLOCKED.equals(event.getEventType())) {
                assertEquals(target.toString(), payload.get("node_id").asText());
            }
        }
    }

    @Test
    void sameEventIdTwiceDoesNotDuplicateOutboxEvents() {
        UUID first = newNode(1);
        UUID eventId = UUID.randomUUID();

        record(eventId, first, true);
        int countFirst = eventsForStudent().size();
        assertTrue(countFirst > 0);

        assertDoesNotThrow(() -> record(eventId, first, true));

        int countSecond = eventsForStudent().size();
        assertEquals(countFirst, countSecond);
    }

    @Test
    void failedResultEnqueuesZeroEvents() {
        UUID first = newNode(1);

        record(UUID.randomUUID(), first, false);

        List<OutboxEventEntity> events = eventsForStudent();
        assertTrue(events.isEmpty());
    }

    @Test
    void nodeWithoutSuccessorsEnqueuesOnlyCompletedEvent() {
        UUID lone = newNode(1);

        record(UUID.randomUUID(), lone, true);

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(1, events.size());
        assertEquals(OutboxService.NODE_COMPLETED, events.get(0).getEventType());
        assertEquals(lone, events.get(0).getAggregateId());
    }

    @Test
    void andRuleWithSinglePrerequisitePassedEnqueuesCompletedAndZeroUnlocked() {
        UUID p1 = newNode(1);
        UUID p2 = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, p1);
        addPrerequisite(target, p2);
        setMode(target, PrerequisiteMode.AND);

        record(UUID.randomUUID(), p1, true);

        List<OutboxEventEntity> events = eventsForStudent();
        assertEquals(1, events.size());
        assertEquals(OutboxService.NODE_COMPLETED, events.get(0).getEventType());
        assertEquals(p1, events.get(0).getAggregateId());
    }

    @Test
    void atomicityRollbackOnBusinessFailure() {
        UUID first = newNode(1);
        UUID eventId = UUID.randomUUID();

        doThrow(new RuntimeException("Simulated business error"))
                .when(prerequisiteService).recordUnlocksAfter(any(), any(), any());

        assertThrows(RuntimeException.class, () -> record(eventId, first, true));

        List<OutboxEventEntity> events = eventsForStudent();
        assertTrue(events.isEmpty());
    }

    @Test
    void enqueueOutsideTransactionThrowsIllegalTransactionStateException() {
        NodeCompletedPayload payload = new NodeCompletedPayload(
                course, student, UUID.randomUUID(), UUID.randomUUID(), section.id()
        );
        assertThrows(IllegalTransactionStateException.class, () ->
                outboxService.enqueue(OutboxService.NODE_COMPLETED, OutboxService.AGGREGATE_NODE,
                        UUID.randomUUID(), course, student, payload)
        );
    }

    /**
     * Eventos de nodos del alumno. Deja afuera BADGE_AWARDED: desde T-20.7 superar un
     * nodo también otorga insignias del sistema, y esos eventos se prueban aparte.
     */
    private List<OutboxEventEntity> eventsForStudent() {
        return outboxEventRepository.findAll().stream()
                .filter(e -> student.toString().equals(e.getMessageKey()) && course.equals(e.getCourseCohortId()))
                .filter(e -> OutboxService.AGGREGATE_NODE.equals(e.getAggregateType()))
                .toList();
    }

    private void record(UUID eventId, UUID nodeId, boolean passed) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(eventId,
                new ChallengeResult(course, student, challengeId, 250, passed));
    }

    private UUID newNode(int sortOrder) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"node-" + sortOrder,sortOrder,UUID.randomUUID(),false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
    }

    private void addPrerequisite(UUID nodeId, UUID prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteNodeId);
        prerequisites.save(edge);
    }

    private void setMode(UUID nodeId, PrerequisiteMode mode) {
        NodeEntity node = nodes.findById(nodeId).orElseThrow();
        node.setPrerequisiteMode(mode);
        nodes.save(node);
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }
}
