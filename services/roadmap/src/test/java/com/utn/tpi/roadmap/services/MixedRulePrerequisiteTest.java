package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleEvaluator;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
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

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Reglas mixtas: una hoja de nodo y una de sección en el mismo AND/OR. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MixedRulePrerequisiteTest {

    @Mock
    private SectionRepository sections;

    @Mock
    private CompletedNodeRepository completedNodes;

    @Mock
    private ContentReadingRepository contentReadings;

    @Mock
    private NodeRepository nodes;

    @Mock
    private RuleReads ruleReads;

    @Mock
    private RuleXpService ruleXp;

    @Mock
    private NodePrerequisiteRepository prerequisites;

    @Mock
    private NodeUnlockRepository nodeUnlocks;

    @Mock
    private XpMovementRepository movements;

    @Mock
    private RuleTreeStore ruleStore;

    private SectionPrerequisiteService sectionService;

    private PrerequisiteService nodeService;

    private final UUID student = UUID.randomUUID();
    private final UUID sectionOwner = UUID.randomUUID();
    private final UUID nodeLeaf = UUID.randomUUID();
    private final UUID sectionLeaf = UUID.randomUUID();
    private final UUID completedInSection = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        CrossUnitEntryRule crossUnitEntryRule = new CrossUnitEntryRule(nodes, ruleReads);
        sectionService = new SectionPrerequisiteService(sections, completedNodes, contentReadings, nodes,
                ruleReads, new RuleEvaluator(), ruleXp);
        nodeService = new PrerequisiteService(prerequisites, nodes, completedNodes, contentReadings,
                nodeUnlocks, movements,
                ruleStore, new RuleEvaluator(), sectionService, ruleXp, ruleReads, crossUnitEntryRule);
    }

    @Test
    @DisplayName("la regla de una unidad exige su hoja de nodo y su hoja de sección")
    void sectionRuleHonorsMixedLeaves() {
        givenMixedTree(sectionOwner, RuleOwnerType.SECTION);
        when(completedNodes.existsByStudentIdAndNodeId(student, nodeLeaf)).thenReturn(true);
        givenSectionComplete(true);

        assertTrue(sectionService.isSatisfied(sectionOwner, student));

        givenSectionComplete(false);

        assertFalse(sectionService.isSatisfied(sectionOwner, student));
    }

    @Test
    @DisplayName("la regla de un nodo exige su hoja de nodo y su hoja de sección")
    void nodeRuleHonorsMixedLeaves() {
        UUID nodeOwner = UUID.randomUUID();
        givenMixedTree(nodeOwner, RuleOwnerType.NODE);
        when(completedNodes.existsByStudentIdAndNodeId(student, nodeLeaf)).thenReturn(true);
        givenSectionComplete(true);

        assertTrue(nodeService.isSatisfied(nodeOwner, student));

        givenSectionComplete(false);

        assertFalse(nodeService.isSatisfied(nodeOwner, student));
    }

    @Test
    void readingSatisfiesANodeLeafWithoutCompletingTheRequiredSection() {
        UUID owner = UUID.randomUUID();
        givenMixedTree(owner, RuleOwnerType.NODE);
        when(nodes.findAllById(any())).thenReturn(List.of(contentNode(nodeLeaf)));
        when(contentReadings.findByStudentIdAndNodeId(student, nodeLeaf))
                .thenReturn(Optional.of(reading(nodeLeaf)));
        givenSectionComplete(false);

        assertFalse(nodeService.isSatisfied(owner, student));

        givenSectionComplete(true);

        assertTrue(nodeService.isSatisfied(owner, student));
        assertTrue(nodeService.gapOf(owner, student).isEmpty());
    }

    @Test
    void historicalReadingDoesNotSatisfyAChallengePrerequisite() {
        UUID owner = UUID.randomUUID();
        givenMixedTree(owner, RuleOwnerType.NODE);
        when(contentReadings.findByStudentIdAndNodeId(student, nodeLeaf))
                .thenReturn(Optional.of(reading(nodeLeaf)));

        assertFalse(nodeService.isSatisfied(owner, student));
    }

    @Test
    void flatAndNeedsBothReadingAndChallengeWhileOrAcceptsEither() {
        UUID owner = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        when(ruleReads.nodeRequirements(owner)).thenReturn(List.of(nodeLeaf, challenge));
        when(ruleReads.nodeMode(owner)).thenReturn(PrerequisiteMode.AND);
        when(nodes.findAllById(any())).thenReturn(List.of(contentNode(nodeLeaf), challengeNode(challenge)));
        when(contentReadings.findByStudentIdAndNodeId(student, nodeLeaf))
                .thenReturn(Optional.of(reading(nodeLeaf)));

        assertFalse(nodeService.isSatisfied(owner, student));

        when(ruleReads.nodeMode(owner)).thenReturn(PrerequisiteMode.OR);
        assertTrue(nodeService.isSatisfied(owner, student));

        when(ruleReads.nodeMode(owner)).thenReturn(PrerequisiteMode.AND);
        when(completedNodes.existsByStudentIdAndNodeId(student, challenge)).thenReturn(true);
        assertTrue(nodeService.isSatisfied(owner, student));
    }

    private void givenMixedTree(UUID owner, RuleOwnerType ownerType) {
        RuleGroup tree = new RuleGroup(PrerequisiteMode.AND, null, List.of(
                new RuleLeaf(nodeLeaf, RuleElementType.NODE),
                new RuleLeaf(sectionLeaf, RuleElementType.SECTION)));
        when(ruleReads.tree(owner, ownerType)).thenReturn(Optional.of(tree));
        when(ruleReads.activeNodes(any())).thenReturn(Set.of(nodeLeaf));
        when(ruleReads.countsAsRequirement(sectionLeaf)).thenReturn(true);
        when(nodes.findById(nodeLeaf)).thenReturn(Optional.of(challengeNode(nodeLeaf)));
        when(nodes.findAllById(any())).thenReturn(List.of(challengeNode(nodeLeaf)));
    }

    private void givenSectionComplete(boolean complete) {
        SectionEntity section = sectionWith(complete);
        when(sections.findWithNodesById(sectionLeaf)).thenReturn(Optional.of(section));
    }

    private SectionEntity sectionWith(boolean complete) {
        NodeEntity node = challengeNode(completedInSection);
        SectionEntity section = new SectionEntity();
        section.setNodes(List.of(node));
        when(completedNodes.existsByStudentIdAndNodeId(student, completedInSection)).thenReturn(complete);
        return section;
    }

    private ContentReadingEntity reading(UUID nodeId) {
        return ContentReadingEntity.builder().studentId(student).nodeId(nodeId).build();
    }

    private static NodeEntity challengeNode(UUID id) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", id);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setMandatory(true);
        return node;
    }

    private static NodeEntity contentNode(UUID id) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", id);
        node.setType(NodeType.CONTENT);
        node.setMandatory(true);
        return node;
    }
}
