package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.outbox.OutboxEventEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-19.4 (HT-19, DEC-017): el resultado del Motor se ubica por el nodo del
 * evento (nodo → sección → roadmap), no por "el roadmap del curso". Sin
 * {@code nodeId} (legacy) sigue yendo al roadmap principal.
 */
@SpringBootTest
class EventRoadmapByNodeTest {

    private static final long XP = 250L;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private ObjectMapper objectMapper;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private RoadmapEntity primary;

    private RoadmapEntity secondary;

    @BeforeEach
    void setUp() {
        primary = roadmaps.saveAndFlush(roadmap(course, true));
        secondary = roadmaps.saveAndFlush(roadmap(course, false));
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    /** Cierre de un nodo del segundo roadmap: XP, completado y NODE_COMPLETED con su sección. */
    @Test
    void closureOfANodeOfTheSecondRoadmapIsRecordedThere() throws Exception {
        node(section(primary), UUID.randomUUID());
        SectionEntity secondSection = section(secondary);
        NodeEntity target = node(secondSection, UUID.randomUUID());

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                target.getChallengeId(), XP, false, true, target.getId(), null, null));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, target.getId()));
        assertEquals(1, movementCount());
        assertEquals(XP, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp());
        List<OutboxEventEntity> completed = outboxEvents.findAll().stream()
                .filter(e -> student.toString().equals(e.getMessageKey()) && course.equals(e.getCourseCohortId()))
                .filter(e -> OutboxService.NODE_COMPLETED.equals(e.getEventType()))
                .toList();
        assertEquals(1, completed.size());
        assertEquals(target.getId(), completed.get(0).getAggregateId());
        JsonNode payload = objectMapper.readTree(completed.get(0).getPayload()).get("payload");
        assertEquals(target.getId().toString(), payload.get("node_id").asText());
        assertEquals(secondSection.getId().toString(), payload.get("section_id").asText());
    }

    /** Nodo de otro curso: la pista no vale, cae a challengeId en el principal del curso del evento. */
    @Test
    void aNodeOfAnotherCourseFallsBackToTheChallengeInThePrimary() {
        RoadmapEntity foreign = roadmaps.saveAndFlush(roadmap(UUID.randomUUID(), true));
        NodeEntity foreignNode = node(section(foreign), UUID.randomUUID());
        NodeEntity inPrimary = node(section(primary), UUID.randomUUID());

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                inPrimary.getChallengeId(), XP, false, true, foreignNode.getId(), null, null));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, inPrimary.getId()));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, foreignNode.getId()));
        assertEquals(1, movementCount());
    }

    /** Nodo de otro curso con un challengeId que el principal no tiene: no reintentable, sin movimientos. */
    @Test
    void aNodeOfAnotherCourseWithAnUnknownChallengeIsNonRetryable() {
        RoadmapEntity foreign = roadmaps.saveAndFlush(roadmap(UUID.randomUUID(), true));
        NodeEntity foreignNode = node(section(foreign), UUID.randomUUID());

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, foreignNode.getChallengeId(), XP, false, true,
                        foreignNode.getId(), null, null)));

        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, foreignNode.getId()));
        assertEquals(0, movementCount());
    }

    /** id_node desconocido: fallback por challengeId en el principal. */
    @Test
    void anUnknownNodeIdFallsBackToTheChallengeInThePrimary() {
        NodeEntity inPrimary = node(section(primary), UUID.randomUUID());

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                inPrimary.getChallengeId(), XP, false, true, UUID.randomUUID(), null, null));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, inPrimary.getId()));
        assertEquals(1, movementCount());
    }

    /** Nodo del 2do roadmap con otro challengeId: la pista no vale, fallback por challengeId en el principal. */
    @Test
    void aMismatchedChallengeOnTheSecondRoadmapNodeFallsBackToThePrimary() {
        NodeEntity inSecondary = node(section(secondary), UUID.randomUUID());
        NodeEntity inPrimary = node(section(primary), UUID.randomUUID());

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                inPrimary.getChallengeId(), XP, false, true, inSecondary.getId(), null, null));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, inPrimary.getId()));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, inSecondary.getId()));
        assertEquals(1, movementCount());
    }

    /** Legacy sin nodeId: se resuelve por challengeId en el principal. */
    @Test
    void aLegacyEventWithoutNodeIdResolvesByChallengeInThePrimary() {
        NodeEntity inPrimary = node(section(primary), UUID.randomUUID());

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                inPrimary.getChallengeId(), XP, false, true));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, inPrimary.getId()));
        assertEquals(1, movementCount());
    }

    /** Legacy sin nodeId: un desafío que solo está en el secundario no se encuentra. */
    @Test
    void aLegacyEventForAChallengeOfTheSecondaryIsNotFound() {
        NodeEntity inSecondary = node(section(secondary), UUID.randomUUID());

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, inSecondary.getChallengeId(), XP, false, true)));
        assertEquals(0, movementCount());
    }

    /** El mismo evento dos veces sobre el segundo roadmap no suma dos veces. */
    @Test
    void theSameEventTwiceOnTheSecondRoadmapCountsOnce() {
        NodeEntity target = node(section(secondary), UUID.randomUUID());
        UUID eventId = UUID.randomUUID();
        ChallengeResult result = new ChallengeResult(course, student, target.getChallengeId(), XP, false, true,
                target.getId(), null, null);

        progressService.recordResult(eventId, result);
        progressService.recordResult(eventId, result);

        assertEquals(1, movementCount());
        assertEquals(XP, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp());
    }

    private long movementCount() {
        return movements.findByStudentIdAndCourseCohortId(student, course, Pageable.unpaged()).getTotalElements();
    }

    private static RoadmapEntity roadmap(UUID courseCohortId, boolean primary) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setName(primary ? "Roadmap principal" : "Roadmap secundario");
        roadmap.setPrimary(primary);
        return roadmap;
    }

    private SectionEntity section(RoadmapEntity roadmap) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        return sections.saveAndFlush(section);
    }

    private NodeEntity node(SectionEntity section, UUID challengeId) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("n");
        node.setSortOrder(1);
        node.setChallengeId(challengeId);
        node.setLivesPolicy(LivesPolicy.STANDARD);
        return nodes.saveAndFlush(node);
    }
}
