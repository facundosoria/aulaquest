package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeUnlockEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.UnlockOrigin;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-58 y HT-20, T-20.2: cuando el alumno llega al XP mínimo de la regla de un nodo, el desbloqueo
 * se registra en {@code node_unlock} y se publica {@code NODE_UNLOCKED}, aunque lo que sumó el XP
 * no sea un prerrequisito de ese nodo, y aunque el intento no apruebe.
 */
@SpringBootTest
class XpUnlockRecordingTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private NodeUnlockRepository unlocks;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private OutboxEventRepository outbox;

    private UUID course;

    private UUID student;

    private SectionResponse section;

    private UUID prerequisite;

    private UUID other;

    private UUID gated;

    @BeforeEach
    void setUp() {
        course = UUID.randomUUID();
        student = UUID.randomUUID();
        section = graphService.createSection(course, new SectionRequest("Unidad con XP", 1));
        prerequisite = newNode(1);
        other = newNode(2);
        gated = newNode(3);
        RuleDto leaf = new RuleDto(null, null, null, prerequisite);
        graphService.updateRules(gated, new RulesRequest(null, null,
                new RuleDto(PrerequisiteMode.AND, 500L, List.of(leaf), null)));
        enroll();
    }

    @Test
    @DisplayName("completar el prerrequisito con 400 XP y llegar a 500 en otro nodo registra el desbloqueo")
    void reachingTheXpOnAnotherNodeRecordsTheUnlock() {
        record(prerequisite, 400, true);
        assertFalse(unlocked(gated));
        assertEquals(0, unlockedEvents().size());

        record(other, 100, true);

        assertTrue(unlocked(gated));
        NodeUnlockEntity row = unlocks.findAll().stream()
                .filter(unlock -> unlock.getStudentId().equals(student) && unlock.getNodeId().equals(gated))
                .findFirst().orElseThrow();
        assertEquals(UnlockOrigin.XP, row.getOrigin());
        assertEquals(null, row.getUnlockedByNodeId());
        assertEquals(1, unlockedEvents().size());
        assertEquals(gated, unlockedEvents().get(0).getAggregateId());
    }

    @Test
    @DisplayName("un intento que no aprueba pero suma XP hasta el mínimo también abre el nodo")
    void aFailedAttemptThatReachesTheXpAlsoOpensTheNode() {
        record(prerequisite, 100, true);

        record(other, 400, false);

        assertTrue(unlocked(gated));
        assertEquals(1, unlockedEvents().size());
    }

    @Test
    @DisplayName("con XP de sobra pero sin el prerrequisito, el nodo sigue sin abrirse")
    void enoughXpWithoutThePrerequisiteDoesNotOpenTheNode() {
        record(other, 600, true);

        assertFalse(unlocked(gated));
        assertEquals(0, unlockedEvents().size());
    }

    @Test
    @DisplayName("un resultado posterior no vuelve a registrar ni a publicar el desbloqueo")
    void aLaterResultDoesNotPublishTwice() {
        record(prerequisite, 500, true);
        assertEquals(1, unlockedEvents().size());

        record(other, 50, true);

        assertEquals(1, unlockedEvents().size());
        assertEquals(1, unlocks.findAll().stream()
                .filter(unlock -> unlock.getStudentId().equals(student) && unlock.getNodeId().equals(gated))
                .count());
    }

    @Test
    @DisplayName("un resultado sin XP no evalúa el XP mínimo")
    void aResultWithoutXpDoesNotOpenAnything() {
        record(prerequisite, 0, true);

        assertFalse(unlocked(gated));
    }

    @Test
    @DisplayName("en un roadmap por roadmap el desbloqueo sale de su propio XP, no del total del curso")
    void aRoadmapScopedRoadmapOpensWithItsOwnXp() {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        roadmaps.saveAndFlush(roadmap);

        record(prerequisite, 400, true);
        assertFalse(unlocked(gated));
        record(other, 100, true);

        assertTrue(unlocked(gated));
        assertEquals(0L, studentCourses.findByCourseCohortIdAndStudentId(course, student)
                .orElseThrow().getTotalXp());
    }

    private boolean unlocked(UUID nodeId) {
        return unlocks.existsByStudentIdAndNodeId(student, nodeId);
    }

    private List<OutboxEventEntity> unlockedEvents() {
        return outbox.findAll().stream()
                .filter(event -> student.toString().equals(event.getMessageKey()))
                .filter(event -> OutboxService.NODE_UNLOCKED.equals(event.getEventType()))
                .toList();
    }

    private void record(UUID nodeId, long xp, boolean passed) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student, challengeId, xp, passed));
    }

    private UUID newNode(int sortOrder) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"node-" + sortOrder,sortOrder,UUID.randomUUID(),true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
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
