package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RecoveryChallengeUseEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/** El desafío de un nodo de recuperación sale del pool de la cohorte, no solo del nodo. */
@ExtendWith(MockitoExtension.class)
class RecoveryChallengeResolverTest {

    @Mock
    private NodeRepository nodes;

    @Mock
    private RecoveryChallengeUseRepository uses;

    @Mock
    private RecoveryChallengeCandidateRepository candidates;

    private RecoveryChallengeResolver resolver;

    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        resolver = new RecoveryChallengeResolver(nodes, uses, candidates);
    }

    @Test
    @DisplayName("un nodo que no es de recuperación conserva su propio desafío")
    void challengeFor_shouldBeEmpty_whenNodeIsNotRecovery() {
        NodeEntity node = nodeOf(LivesPolicy.STANDARD);

        assertTrue(resolver.challengeFor(node, studentId).isEmpty());
    }

    @Test
    @DisplayName("elige un desafío del pool distinto al del nodo y de forma estable")
    void challengeFor_shouldPickAnotherChallengeOfThePool() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID other = UUID.randomUUID();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node, nodeOfChallenge(other)));

        Optional<UUID> first = resolver.challengeFor(node, studentId);
        Optional<UUID> second = resolver.challengeFor(node, studentId);

        assertEquals(Optional.of(other), first);
        assertEquals(first, second);
        assertNotEquals(Optional.of(node.getChallengeId()), first);
    }

    @Test
    @DisplayName("ignora los desafíos de otra sección del roadmap")
    void challengeFor_shouldIgnoreChallengesOfAnotherSection() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID sameSection = UUID.randomUUID();
        UUID otherSection = UUID.randomUUID();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(
                        node,
                        nodeOfChallengeInSection(sectionId, sameSection),
                        nodeOfChallengeInSection(UUID.randomUUID(), otherSection)));

        assertEquals(Optional.of(sameSection), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("con un solo desafío en el pool repite el del nodo, que un intento LIVES admite")
    void challengeFor_shouldKeepTheNodeChallenge_whenThePoolHasOne() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node));

        assertEquals(Optional.of(node.getChallengeId()), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("sin nodos en el pool conserva el desafío del nodo")
    void challengeFor_shouldKeepTheNodeChallenge_whenThePoolIsEmpty() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of());

        assertEquals(Optional.of(node.getChallengeId()), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("después de un intento cerrado avanza al siguiente desafío del pool")
    void challengeFor_shouldAdvanceToTheNextChallenge_whenTheLastUseIsInThePool() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> candidates = Stream.of(first, second).sorted().toList();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node, nodeOfChallenge(first), nodeOfChallenge(second)));
        when(uses.findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, node.getId()))
                .thenReturn(Optional.of(useOf(candidates.get(0))));

        assertEquals(Optional.of(candidates.get(1)), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("rota sobre todos los desafíos de la sección, también los agregados después")
    void challengeFor_shouldVisitEveryChallengeOfTheSection() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        List<UUID> sorted = Stream.of(a, b, c).sorted().toList();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node, nodeOfChallenge(a), nodeOfChallenge(b), nodeOfChallenge(c)));
        when(uses.findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, node.getId()))
                .thenReturn(Optional.of(useOf(sorted.get(0))), Optional.of(useOf(sorted.get(1))),
                        Optional.of(useOf(sorted.get(2))));

        assertEquals(Optional.of(sorted.get(1)), resolver.challengeFor(node, studentId));
        assertEquals(Optional.of(sorted.get(2)), resolver.challengeFor(node, studentId));
        assertEquals(Optional.of(sorted.get(0)), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("al llegar al final del pool vuelve al primero")
    void challengeFor_shouldWrapAround_whenTheLastUseIsTheLastChallenge() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> candidates = Stream.of(first, second).sorted().toList();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node, nodeOfChallenge(first), nodeOfChallenge(second)));
        when(uses.findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, node.getId()))
                .thenReturn(Optional.of(useOf(candidates.get(1))));

        assertEquals(Optional.of(candidates.get(0)), resolver.challengeFor(node, studentId));
    }

    @Test
    @DisplayName("si el último desafío ya no está en el pool vuelve a la elección estable")
    void challengeFor_shouldFallBackToStablePick_whenTheLastUseLeftThePool() {
        NodeEntity node = nodeOf(LivesPolicy.RECOVERY);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node, nodeOfChallenge(first), nodeOfChallenge(second)));
        when(uses.findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, node.getId()))
                .thenReturn(Optional.of(useOf(missing)));

        Optional<UUID> firstCall = resolver.challengeFor(node, studentId);
        Optional<UUID> secondCall = resolver.challengeFor(node, studentId);

        assertEquals(firstCall, secondCall);
        assertNotEquals(Optional.of(missing), firstCall);
    }

    private RecoveryChallengeUseEntity useOf(UUID challengeId) {
        return RecoveryChallengeUseEntity.builder().challengeId(challengeId).build();
    }

    private NodeEntity nodeOf(LivesPolicy policy) {
        return nodeOfSection(sectionId, policy);
    }

    private NodeEntity nodeOfSection(UUID section, LivesPolicy policy) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setLivesPolicy(policy);
        node.setChallengeId(UUID.randomUUID());
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        SectionEntity sectionEntity = new SectionEntity();
        ReflectionTestUtils.setField(sectionEntity, "id", section);
        sectionEntity.setRoadmap(roadmap);
        node.setSection(sectionEntity);
        return node;
    }

    private NodeEntity nodeOfChallenge(UUID challengeId) {
        NodeEntity node = nodeOf(LivesPolicy.STANDARD);
        node.setChallengeId(challengeId);
        return node;
    }

    private NodeEntity nodeOfChallengeInSection(UUID section, UUID challengeId) {
        NodeEntity node = nodeOfSection(section, LivesPolicy.STANDARD);
        node.setChallengeId(challengeId);
        return node;
    }
}
