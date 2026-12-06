package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.NodeUnlockEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.UnlockOrigin;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-03.3: un resultado aprobado registra en {@code node_unlock} los nodos que
 * el alumno alcanza recién ahora (D-T033-01). Se invoca {@link ProgressService}
 * directo, sin broker. La base es compartida entre tests: todo se filtra por el
 * curso y el alumno propios de cada caso.
 */
@SpringBootTest
class NodeUnlockOnResultTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private NodeUnlockRepository nodeUnlocks;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private PrerequisiteService prerequisiteService;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private SectionResponse section;

    @BeforeEach
    void setUp() {
        section = graphService.createSection(course, new SectionRequest("Intro", 1));
        enroll();
    }

    @Test
    void andRuleUnlocksOnlyWhenEveryPrerequisiteIsPassed() {
        UUID first = newNode(1);
        UUID second = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, first);
        addPrerequisite(target, second);

        pass(first);
        assertFalse(nodeUnlocks.existsByStudentIdAndNodeId(student, target));

        pass(second);
        assertTrue(nodeUnlocks.existsByStudentIdAndNodeId(student, target));
    }

    /** La fila dice por qué existe: qué nodo la abrió y con qué evento (T-03.3). */
    @Test
    void theUnlockRecordsTheActionThatOpenedIt() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);
        UUID eventId = UUID.randomUUID();

        record(eventId, first, true);

        NodeUnlockEntity unlock = nodeUnlocks.findByStudentIdAndNodeId(student, target).orElseThrow();
        assertEquals(UnlockOrigin.PROGRESS, unlock.getOrigin());
        assertEquals(first, unlock.getUnlockedByNodeId());
        assertEquals(eventId, unlock.getUnlockedByEventId());
    }

    /** Una regla que crece rige para todos: quien nunca intentó el nodo y no cumple lo nuevo queda bloqueado. */
    @Test
    void aRuleChangeBlocksAStudentWhoNeverTriedTheNode() {
        UUID first = newNode(1);
        UUID second = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, first);
        pass(first);
        assertTrue(prerequisiteService.isSatisfied(target, student));

        addPrerequisite(target, second);

        assertFalse(prerequisiteService.isSatisfied(target, student));
        assertTrue(prerequisiteService.gapOf(target, student).isPresent());
    }

    /** Quien ya cerró un intento, aunque lo haya reprobado, conserva el acceso para reintentar. */
    @Test
    void aStudentWithAFailedAttemptKeepsAccessAfterTheRuleGrows() {
        UUID first = newNode(1);
        UUID second = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, first);
        pass(first);
        record(UUID.randomUUID(), target, false);

        addPrerequisite(target, second);

        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, target));
        assertTrue(prerequisiteService.isSatisfied(target, student));
    }

    /** Un nodo ya superado no se pierde cuando la regla crece. */
    @Test
    void aStudentWhoPassedTheNodeKeepsAccessAfterTheRuleGrows() {
        UUID first = newNode(1);
        UUID second = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, first);
        pass(first);
        pass(target);

        addPrerequisite(target, second);

        assertTrue(prerequisiteService.isSatisfied(target, student));
    }

    /** Un acceso viejo guardado en node_unlock ya no alcanza por sí solo: manda la regla vigente. */
    @Test
    void aStoredUnlockWithoutAResultNoLongerOpensTheNode() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);
        nodeUnlocks.save(NodeUnlockEntity.builder().studentId(student).nodeId(target)
                .origin(UnlockOrigin.XP).build());

        assertFalse(prerequisiteService.isSatisfied(target, student));
    }

    @Test
    void orRuleUnlocksWithASinglePrerequisite() {
        UUID first = newNode(1);
        UUID second = newNode(2);
        UUID target = newNode(3);
        addPrerequisite(target, first);
        addPrerequisite(target, second);
        setMode(target, PrerequisiteMode.OR);

        pass(first);

        assertTrue(nodeUnlocks.existsByStudentIdAndNodeId(student, target));
    }

    @Test
    void aNodeWithoutSuccessorsWritesNothing() {
        UUID last = newNode(1);

        pass(last);

        assertEquals(0, unlockedStudents(last).size());
        assertTrue(prerequisites.findByPrerequisiteNodeId(last).isEmpty());
    }

    @Test
    void aFailedResultRecordsTheMovementButNeitherCompletionNorUnlock() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);

        record(UUID.randomUUID(), first, false);

        assertEquals(1, movementCount());
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, first));
        assertFalse(nodeUnlocks.existsByStudentIdAndNodeId(student, target));
    }

    @Test
    void anAlreadyCompletedNodeStoresTheRepeatWithZeroXpAndNoNewUnlock() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);

        pass(first);
        assertEquals(1, movementCount());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, first));
        assertTrue(nodeUnlocks.existsByStudentIdAndNodeId(student, target));

        UUID retryEvent = UUID.randomUUID();
        assertDoesNotThrow(() -> record(retryEvent, first, true));
        assertTrue(movements.existsByEventId(retryEvent));
        assertEquals(2, movementCount());
        assertEquals(1, completedNodes.findStudentIdsByNodeId(first).stream().filter(student::equals).count());
        assertEquals(1, unlockedStudents(target).stream().filter(student::equals).count());
    }

    @Test
    void theSameEventIdTwiceLeavesOneRowInEachTable() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);
        UUID eventId = UUID.randomUUID();

        record(eventId, first, true);
        record(eventId, first, true);

        assertEquals(1, movementCount());
        assertEquals(1, completedNodes.findStudentIdsByNodeId(first).stream().filter(student::equals).count());
        assertEquals(1, unlockedStudents(target).stream().filter(student::equals).count());
    }

    /** El profesor ya congeló el desbloqueo (HU-13 CA4): el evento no falla ni duplica. */
    @Test
    void anUnlockAlreadyFrozenByTheProfessorIsNotDuplicated() {
        UUID first = newNode(1);
        UUID target = newNode(2);
        addPrerequisite(target, first);
        nodeUnlocks.save(NodeUnlockEntity.builder().studentId(student).nodeId(target)
                .origin(UnlockOrigin.XP).build());

        assertDoesNotThrow(() -> pass(first));

        assertEquals(1, unlockedStudents(target).stream().filter(student::equals).count());
    }

    /**
     * D-T033-03: las dos rutas que escriben `node_unlock` (progreso del alumno
     * y congelado del profesor) corren en transacciones distintas y compiten
     * por `uq_node_unlock`. El insert resuelve el choque adentro: el segundo
     * no inserta, no duplica y sobre todo no revienta la transacción de quien
     * llegó tarde, que en el caso del profesor no tiene reintento.
     */
    @Test
    @Transactional
    void aSecondInsertOfTheSameUnlockDoesNothingInsteadOfFailing() {
        UUID target = newNode(1);
        UUID cause = newNode(2);

        int first = nodeUnlocks.insertIfAbsent(UUID.randomUUID(), student, target,
                UnlockOrigin.PROGRESS.name(), cause, UUID.randomUUID(), Instant.now());
        int second = nodeUnlocks.insertIfAbsent(UUID.randomUUID(), student, target,
                UnlockOrigin.XP.name(), null, null, Instant.now());

        assertEquals(1, first);
        assertEquals(0, second);
        assertEquals(1, unlockedStudents(target).stream().filter(student::equals).count());
        assertEquals(UnlockOrigin.PROGRESS,
                nodeUnlocks.findByStudentIdAndNodeId(student, target).orElseThrow().getOrigin());
    }

    private void pass(UUID nodeId) {
        record(UUID.randomUUID(), nodeId, true);
    }

    /**
     * D-EVCIERRE-02: el {@code nodeId} del evento de cierre v3 es la resolución
     * primaria. Con el mismo desafío en dos nodos, el {@code nodeId} del evento
     * completa ESE nodo y no se lanza {@code node.challenge-ambiguous}.
     */
    @Test
    void nodeIdResolvesTheNodeEvenWhenTheChallengeIsAmbiguous() {
        UUID sharedChallenge = UUID.randomUUID();
        UUID first = newNodeWithChallenge(1, sharedChallenge);
        UUID second = newNodeWithChallenge(2, sharedChallenge);

        assertDoesNotThrow(() -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, sharedChallenge, 250, false, true, second, null, null)));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, second));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, first));
        assertEquals(1, movementCount());
    }

    /**
     * D-EVCIERRE-02: un {@code nodeId} presente pero con un {@code challengeId}
     * distinto al del evento NO gana ni completa ese nodo. El desajuste se
     * registra vía WARN {@code error.node.id-hint-mismatch} y se cae al fallback
     * por {@code challengeId}, que completa el nodo A (el del desafío del evento)
     * y deja B sin completar.
     */
    @Test
    void aMismatchedNodeIdFallsBackToTheChallengeResolution() {
        UUID challengeX = UUID.randomUUID();
        UUID challengeY = UUID.randomUUID();
        UUID nodeA = newNodeWithChallenge(1, challengeX);
        UUID nodeB = newNodeWithChallenge(2, challengeY);

        assertDoesNotThrow(() -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challengeX, 250, false, true, nodeB, null, null)));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, nodeA));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, nodeB));
        assertEquals(1, movementCount());
    }

    /** Legacy sin {@code nodeId}: mismo desafío en dos nodos sigue siendo ambiguo. */
    @Test
    void anAbsentNodeIdHintWithTheSameChallengeInTwoNodesStaysAmbiguous() {
        UUID sharedChallenge = UUID.randomUUID();
        newNodeWithChallenge(1, sharedChallenge);
        newNodeWithChallenge(2, sharedChallenge);

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, sharedChallenge, 250, false, true)));
        assertEquals(0, movementCount());
    }

    /** {@code nodeId} desconocido: cae al fallback por challengeId, que sigue siendo ambiguo. */
    @Test
    void anUnknownNodeIdHintFallsBackToTheAmbiguousChallengeResolution() {
        UUID sharedChallenge = UUID.randomUUID();
        UUID first = newNodeWithChallenge(1, sharedChallenge);
        UUID second = newNodeWithChallenge(2, sharedChallenge);

        assertThrows(NonRetryableEventException.class, () -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, sharedChallenge, 250, false, true, UUID.randomUUID(), null, null)));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, first));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, second));
        assertEquals(0, movementCount());
    }

    /** {@code nodeId} presente con un solo nodo: mismo comportamiento que antes. */
    @Test
    void aNodeIdHintResolvesTheSingleNodeExactlyAsBefore() {
        UUID node = newNode(1);
        UUID challengeId = nodes.findById(node).orElseThrow().getChallengeId();

        assertDoesNotThrow(() -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challengeId, 250, false, true, node, null, null)));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, node));
        assertEquals(1, movementCount());
    }

    /**
     * D-EVCIERRE-02: un {@code nodeId} que apunta a un nodo de contenido
     * ({@code challengeId} null) no gana ni completa ese nodo. Se cae al
     * fallback por {@code challengeId}, que completa el nodo del desafío del
     * evento.
     */
    @Test
    void aNodeIdHintToAContentNodeFallsBackToTheChallengeResolution() {
        UUID challengeId = UUID.randomUUID();
        UUID contentNode = newContentNode(1);
        UUID challengeNode = newNodeWithChallenge(2, challengeId);

        assertDoesNotThrow(() -> progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challengeId, 250, false, true, contentNode, null, null)));

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, challengeNode));
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, contentNode));
        assertEquals(1, movementCount());
    }

    /** Un {@code challengeId} sin ningún nodo en el roadmap no completa nada. */
    @Test
    void aChallengeWithNoNodeFailsAsNotFound() {
        UUID orphanChallenge = UUID.randomUUID();
        newNodeWithChallenge(1, UUID.randomUUID());

        NonRetryableEventException ex = assertThrows(NonRetryableEventException.class,
                () -> progressService.recordResult(UUID.randomUUID(),
                        new ChallengeResult(course, student, orphanChallenge, 250, false, true)));
        assertTrue(ex.getMessage().contains(orphanChallenge.toString()),
                () -> "El mensaje debe identificar el desafío sin nodo: " + ex.getMessage());
        assertEquals(0, movementCount());
    }

    private void record(UUID eventId, UUID nodeId, boolean passed) {
        UUID challengeId = nodes.findById(nodeId).orElseThrow().getChallengeId();
        progressService.recordResult(eventId,
                new ChallengeResult(course, student, challengeId, 250, passed));
    }

    private long movementCount() {
        return movements.findByStudentIdAndCourseCohortId(student, course, Pageable.unpaged()).getTotalElements();
    }

    private UUID newNode(int sortOrder) {
        return newNodeWithChallenge(sortOrder, UUID.randomUUID());
    }

    private UUID newNodeWithChallenge(int sortOrder, UUID challengeId) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"n" + sortOrder,sortOrder,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
    }

    private UUID newContentNode(int sortOrder) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.CONTENT,"c" + sortOrder,sortOrder,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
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

    private List<UUID> unlockedStudents(UUID nodeId) {
        return nodeUnlocks.findAll().stream()
                .filter(unlock -> nodeId.equals(unlock.getNodeId()))
                .map(unlock -> unlock.getStudentId())
                .toList();
    }
}
