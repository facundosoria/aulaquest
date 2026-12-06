package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Cycle detection over the mixed dependency graph of a roadmap. An edge can come from a flat
 * prerequisite row or from a rule tree, and units add implicit edges: a node needs its unit
 * to be entered, entering a zone needs its parent entered, and completing a unit needs every
 * mandatory node of the unit and of its zones. The repositories are mocked so each test
 * declares exactly the edges it needs.
 */
class DependencyGraphServiceTest {

    private static final String ERROR = "node.prerequisite-cycle";

    private NodePrerequisiteRepository nodePrerequisites;

    private SectionPrerequisiteRepository sectionPrerequisites;

    private RuleTreeStore ruleTrees;

    private NodeRepository nodes;

    private SectionRepository sections;

    private DependencyGraphService service;

    private SectionEntity unit;

    @BeforeEach
    void setUp() {
        nodePrerequisites = mock(NodePrerequisiteRepository.class);
        sectionPrerequisites = mock(SectionPrerequisiteRepository.class);
        ruleTrees = mock(RuleTreeStore.class);
        nodes = mock(NodeRepository.class);
        sections = mock(SectionRepository.class);
        service = new DependencyGraphService(nodePrerequisites, sectionPrerequisites, ruleTrees, nodes, sections);
        unit = section(null);
    }

    private SectionEntity section(SectionEntity parent) {
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(new RoadmapEntity());
        section.setParentSection(parent);
        if (parent != null) {
            parent.getSubsections().add(section);
        }
        when(sections.findById(section.getId())).thenReturn(Optional.of(section));
        return section;
    }

    private NodeEntity node(SectionEntity owner, boolean mandatory) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(owner);
        node.setMandatory(mandatory);
        owner.getNodes().add(node);
        when(nodes.findById(node.getId())).thenReturn(Optional.of(node));
        return node;
    }

    /** Flat edge: {@code node} requires {@code prerequisite}. */
    private void requiresFlat(NodeEntity node, NodeEntity prerequisite) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(node.getId());
        edge.setPrerequisiteNodeId(prerequisite.getId());
        when(nodePrerequisites.findByNodeId(node.getId())).thenReturn(List.of(edge));
    }

    /** Flat edge: {@code section} requires {@code prerequisite} to be completed. */
    private void requiresFlat(SectionEntity section, SectionEntity prerequisite) {
        SectionPrerequisiteEntity edge = new SectionPrerequisiteEntity();
        edge.setSectionId(section.getId());
        edge.setPrerequisiteSectionId(prerequisite.getId());
        when(sectionPrerequisites.findBySectionId(section.getId())).thenReturn(List.of(edge));
    }

    @Test
    @DisplayName("a node chain closes a cycle only when the new prerequisite already depends on the node")
    void flatNodeCycle() {
        NodeEntity a = node(unit, true);
        NodeEntity b = node(unit, true);
        NodeEntity c = node(unit, true);
        requiresFlat(b, a);
        requiresFlat(c, b);

        // c -> b -> a already exists, so making a require c would close the loop.
        assertTrue(service.closesCycle(a.getId(), c.getId()));
        assertFalse(service.closesCycle(c.getId(), a.getId()));
        assertFalse(service.closesCycle(a.getId(), UUID.randomUUID()));
    }

    @Test
    @DisplayName("rule-tree leaves count as dependencies just like flat rows")
    void ruleTreeEdges() {
        NodeEntity a = node(unit, true);
        NodeEntity b = node(unit, true);
        when(ruleTrees.find(b.getId(), RuleOwnerType.NODE)).thenReturn(Optional.of(RuleGroup.or(
                RuleGroup.leaf(a.getId()))));

        assertTrue(service.closesCycle(a.getId(), b.getId()));
    }

    @Test
    @DisplayName("assertNoCycle throws a 409 that names the owner and the offending leaf")
    void assertNoCycleThrows() {
        NodeEntity a = node(unit, true);
        NodeEntity b = node(unit, true);
        requiresFlat(b, a);

        ApiException failure = assertThrows(ApiException.class,
                () -> service.assertNoCycle(RuleOwnerType.NODE, a.getId(), RuleGroup.and(RuleGroup.leaf(b.getId())),
                        ERROR));

        assertEquals(ERROR, failure.getMessageKey());
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(List.of(a.getId(), b.getId()), List.of(failure.getArgs()[0], failure.getArgs()[1]));
    }

    @Test
    @DisplayName("an acyclic tree passes")
    void acyclicTreePasses() {
        NodeEntity a = node(unit, true);
        NodeEntity b = node(unit, true);

        assertDoesNotThrow(() -> service.assertNoCycle(RuleOwnerType.NODE, b.getId(),
                RuleGroup.and(RuleGroup.leaf(a.getId())), ERROR));
    }

    @Test
    @DisplayName("completing a unit depends on its mandatory nodes, so a node cannot require its own unit")
    void nodeCannotRequireItsOwnUnitCompletion() {
        NodeEntity mandatory = node(unit, true);
        RuleGroup requiresUnit = RuleGroup.and(new com.utn.tpi.roadmap.rules.RuleLeaf(unit.getId(),
                com.utn.tpi.roadmap.rules.RuleElementType.SECTION));

        assertThrows(ApiException.class,
                () -> service.assertNoCycle(RuleOwnerType.NODE, mandatory.getId(), requiresUnit, ERROR));
    }

    @Test
    @DisplayName("optional nodes do not block unit completion, so requiring the unit from one is allowed")
    void optionalNodeMayRequireItsUnit() {
        node(unit, true);
        NodeEntity optional = node(unit, false);
        RuleGroup requiresUnit = RuleGroup.and(new com.utn.tpi.roadmap.rules.RuleLeaf(unit.getId(),
                com.utn.tpi.roadmap.rules.RuleElementType.SECTION));

        assertDoesNotThrow(() -> service.assertNoCycle(RuleOwnerType.NODE, optional.getId(), requiresUnit, ERROR));
    }

    @Test
    @DisplayName("mandatory nodes of nested zones also count toward completing the parent unit")
    void zoneNodesBlockParentCompletion() {
        SectionEntity zone = section(unit);
        NodeEntity inZone = node(zone, true);
        RuleGroup requiresParent = RuleGroup.and(new com.utn.tpi.roadmap.rules.RuleLeaf(unit.getId(),
                com.utn.tpi.roadmap.rules.RuleElementType.SECTION));

        assertThrows(ApiException.class,
                () -> service.assertNoCycle(RuleOwnerType.NODE, inZone.getId(), requiresParent, ERROR));
    }

    @Test
    @DisplayName("entering a unit gates its nodes: a node reaches whatever its unit requires")
    void nodeInheritsUnitPrerequisites() {
        SectionEntity other = section(null);
        NodeEntity blocker = node(other, true);
        NodeEntity inUnit = node(unit, true);
        // unit requires `other` completed, and `other` can only complete through `blocker`.
        requiresFlat(unit, other);

        // blocker requiring inUnit would deadlock: inUnit -> enter(unit) -> complete(other) -> blocker.
        assertTrue(service.closesCycle(blocker.getId(), inUnit.getId()));
        assertFalse(service.closesCycle(inUnit.getId(), blocker.getId()));
    }

    @Test
    @DisplayName("entering a zone requires entering its parent, so the parent's prerequisites propagate downwards")
    void zoneInheritsParentEntry() {
        SectionEntity zone = section(unit);
        SectionEntity other = section(null);
        NodeEntity blocker = node(other, true);
        NodeEntity inZone = node(zone, true);
        requiresFlat(unit, other);

        assertTrue(service.closesCycle(blocker.getId(), inZone.getId()));
    }

    @Test
    @DisplayName("section owners: requiring a unit that itself requires the owner is a cycle")
    void sectionCycle() {
        SectionEntity other = section(null);
        requiresFlat(other, unit);

        assertTrue(service.closesCycle(RuleOwnerType.SECTION, unit.getId(),
                RuleGroup.and(RuleGroup.leaf(other.getId()))));
        assertFalse(service.closesCycle(RuleOwnerType.SECTION, other.getId(),
                RuleGroup.and(RuleGroup.leaf(unit.getId()))));
    }

    @Test
    @DisplayName("transitive prerequisites include the roots and terminate on cycles")
    void transitiveClosureTerminates() {
        NodeEntity a = node(unit, true);
        NodeEntity b = node(unit, true);
        NodeEntity c = node(unit, true);
        requiresFlat(a, b);
        requiresFlat(b, c);
        // A deliberate cycle that validation would reject: the traversal must still stop.
        NodePrerequisiteEntity back = new NodePrerequisiteEntity();
        back.setNodeId(c.getId());
        back.setPrerequisiteNodeId(a.getId());
        when(nodePrerequisites.findByNodeId(c.getId())).thenReturn(List.of(back));

        Set<UUID> closure = service.transitiveNodePrerequisites(Set.of(a.getId()));

        assertEquals(Set.of(a.getId(), b.getId(), c.getId()), closure);
    }
}
