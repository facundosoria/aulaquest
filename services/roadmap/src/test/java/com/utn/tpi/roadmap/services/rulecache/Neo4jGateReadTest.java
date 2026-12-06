package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.StoredRuleDocument;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.graph.read.Neo4jStructureLoader;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncSchedulingConfig;
import com.utn.tpi.roadmap.graph.sync.Neo4jGraphCounter;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.services.ChallengeParameterResolver;
import com.utn.tpi.roadmap.services.EffectiveCourseParameterService;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real GateService/RuleReads transactions and H2 student facts, with a controlled Neo4j boundary. */
@SpringBootTest(properties = {
        "app.features.graph-sync.retry-initial-delay-ms=86400000",
        "app.features.graph-sync.reconcile-delay-ms=86400000"
})
@AutoConfigureMockMvc
class Neo4jGateReadTest {
    @Autowired private MockMvc mvc;
    @Autowired private GateService gate;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private RoadmapRepository roadmaps;
    @Autowired private SectionRepository sections;
    @Autowired private NodeRepository nodes;
    @Autowired private NodePrerequisiteRepository prerequisites;
    @Autowired private SectionPrerequisiteRepository sectionPrerequisites;
    @Autowired private CompletedNodeRepository completed;
    @Autowired private RuleTreeStore trees;
    @MockitoBean private Neo4jStructureLoader projected;
    @MockitoSpyBean private GraphSyncMarks marks;
    @MockitoBean private Neo4jGraphCounter counter;
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR) private TaskExecutor copies;
    @MockitoBean private EnrollmentResolver enrollment;
    @MockitoBean private GroupAccessService groups;
    @MockitoBean private InventoryClient inventory;
    @MockitoBean private ChallengeParameterResolver parameters;
    @MockitoBean private EffectiveCourseParameterService courseParameters;

    private final UUID cohort = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private RoadmapEntity roadmap;
    private SectionEntity section;
    private NodeEntity requirement;
    private NodeEntity target;

    @BeforeEach
    void fixture() {
        RoadmapEntity map = new RoadmapEntity();
        map.setCourseCohortId(cohort);
        roadmap = roadmaps.saveAndFlush(map);
        SectionEntity unit = new SectionEntity();
        unit.setRoadmap(roadmap);
        unit.setName("B4 unit");
        section = sections.saveAndFlush(unit);
        requirement = node("Requirement");
        target = node("Target");
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(target.getId());
        edge.setPrerequisiteNodeId(requirement.getId());
        prerequisites.saveAndFlush(edge);
        when(marks.of(roadmap.getId())).thenReturn(Optional.empty());
        when(enrollment.ensureEnrolled(cohort, student)).thenReturn(true);
        when(groups.accessIncludingDates(any(), any(), any(), any())).thenReturn(UnitAccess.ALLOWED);
        when(inventory.fetchLives(cohort, student)).thenReturn(new StudentLives(cohort, student, 3, 0));
    }

    @Test
    void projectedRulesAndPostgresCompletionProduceTheSameGateDecision() {
        available(true);
        assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                .isEqualTo(GateReason.PREREQUISITE_PENDING);
        completed.saveAndFlush(CompletedNodeEntity.builder().studentId(student)
                .nodeId(requirement.getId()).build());
        assertThat(gate.evaluate(cohort, target.getId(), student).eligible()).isTrue();
        verify(projected, times(2)).load(roadmap.getId());
    }

    @Test
    void gateActuallyReadsTheProjectionRatherThanSilentlyUsingPostgresRules() {
        // Deliberately different fixture: PG requires a node, the projection has no requirements.
        available(false);
        assertThat(gate.evaluate(cohort, target.getId(), student).eligible()).isTrue();
        verify(projected).load(roadmap.getId());
    }

    @Test
    void originalStoredTreeRetainsAnUnlockEarnedBeforeALeafWasDeleted() {
        completed.saveAndFlush(CompletedNodeEntity.builder().studentId(student)
                .nodeId(requirement.getId()).build());
        requirement.softDelete();
        nodes.saveAndFlush(requirement);
        RuleGroup original = RuleGroup.or(RuleGroup.leaf(requirement.getId()), RuleGroup.leaf(UUID.randomUUID()));
        trees.replace(target.getId(), RuleOwnerType.NODE, cohort, original);
        Neo4jStructure graph = available(false);
        graph.nodesBySection().get(section.getId()).get(0).setDeletedAt(Instant.now());
        GraphNode projectedTarget = graph.nodesBySection().get(section.getId()).get(1);
        projectedTarget.setStoredRule(true);
        projectedTarget.setStoredRuleJson(StoredRuleDocument.encode(original));
        assertThat(gate.evaluate(cohort, target.getId(), student).eligible()).isTrue();
        verify(projected).load(roadmap.getId());
    }

    @Test
    void requiresNewGetsItsOwnSnapshotAndRestoresTheOuterSnapshot() {
        available(true);
        TransactionTemplate outer = new TransactionTemplate(transactions);
        outer.setReadOnly(true);
        TransactionTemplate inner = new TransactionTemplate(transactions);
        inner.setReadOnly(true);
        inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        outer.executeWithoutResult(status -> {
            assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                    .isEqualTo(GateReason.PREREQUISITE_PENDING);
            inner.executeWithoutResult(nested -> {
                gate.evaluate(cohort, target.getId(), student);
                gate.evaluate(cohort, target.getId(), student);
            });
            gate.evaluate(cohort, target.getId(), student);
        });
        verify(projected, times(2)).load(roadmap.getId());
    }

    @Test
    void pendingCopyUsesPostgresAndKeepsTheGateClosed() {
        when(marks.of(roadmap.getId())).thenReturn(Optional.of(
                new GraphSyncMarks.PendingMark(roadmap.getId(), Instant.now(), 0, 1)));
        assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                .isEqualTo(GateReason.PREREQUISITE_PENDING);
        verifyNoInteractions(projected, counter);
    }

    @Test
    void olderStoredTreeProjectionWithoutTheOriginalDocumentUsesPostgres() {
        Neo4jStructure graph = available(false);
        graph.nodesBySection().get(section.getId()).get(1).setStoredRule(true);
        assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                .isEqualTo(GateReason.PREREQUISITE_PENDING);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "-0.5", "100.0", "1e2", "\"100\"", "\"\"", "\" \"",
            "true", "9223372036854775808"})
    void mistypedProjectedXpFallsBackToTheActualPostgresPrerequisite(String literal) {
        Neo4jStructure graph = available(false);
        GraphNode projectedTarget = graph.nodesBySection().get(section.getId()).get(1);
        projectedTarget.setStoredRule(true);
        projectedTarget.setStoredRuleJson("{\"op\":\"AND\",\"min_xp\":" + literal + ",\"operands\":[]}");

        assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                .isEqualTo(GateReason.PREREQUISITE_PENDING);
        completed.saveAndFlush(CompletedNodeEntity.builder().studentId(student)
                .nodeId(requirement.getId()).build());

        assertThat(gate.evaluate(cohort, target.getId(), student).eligible()).isTrue();
        verify(projected, times(2)).load(roadmap.getId());
    }

    @Test
    void studentGateWithTheCourseOrganizationKeepsTheProjectedRestriction() throws Exception {
        available(true);
        mvc.perform(studentGate().header("X-Organization-Id", TestOrganization.ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("prerequisite_pending"));
        verify(projected).load(roadmap.getId());
    }

    @Test
    void studentGateFromAnotherOrganizationNeverConsultsTheProjection() throws Exception {
        mvc.perform(studentGate().header("X-Organization-Id", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(projected, counter);
    }

    @Test
    void studentGateWithoutOrganizationNeverConsultsTheProjection() throws Exception {
        mvc.perform(studentGate()).andExpect(status().isNotFound());
        verifyNoInteractions(projected, counter);
    }

    @Test
    void graphReadAndRuleCacheKeepTheCrossUnitEntryException() {
        SectionEntity blockedUnit = section("Blocked unit");
        NodeEntity blocker = nodeIn(blockedUnit, "Unfinished blocker");
        blocker.setMandatory(true);
        nodes.saveAndFlush(blocker);
        SectionEntity sourceUnit = section("Source unit");
        NodeEntity source = nodeIn(sourceUnit, "Cross-unit leaf");
        completed.saveAndFlush(CompletedNodeEntity.builder().studentId(student).nodeId(source.getId()).build());

        SectionPrerequisiteEntity unitRequirement = new SectionPrerequisiteEntity();
        unitRequirement.setSectionId(section.getId());
        unitRequirement.setPrerequisiteSectionId(blockedUnit.getId());
        sectionPrerequisites.saveAndFlush(unitRequirement);

        Neo4jStructure graph = new Neo4jStructure(
                new Neo4jStructure.RoadmapData(roadmap.getId(), cohort, false, List.of()),
                List.of(graphSection(section, List.of(blockedUnit.getId())), graphSection(blockedUnit, List.of()),
                        graphSection(sourceUnit, List.of())),
                Map.of(section.getId(), List.of(graphNode(requirement, null),
                                graphNode(target, StoredRuleDocument.encode(RuleGroup.and(RuleGroup.leaf(source.getId()))))),
                        blockedUnit.getId(), List.of(graphNode(blocker, null)),
                        sourceUnit.getId(), List.of(graphNode(source, null))), Map.of(), List.of(), Map.of());
        when(marks.of(roadmap.getId())).thenReturn(Optional.empty());
        when(counter.isActive(roadmap.getId())).thenReturn(true);
        when(projected.load(roadmap.getId())).thenReturn(Optional.of(graph));

        assertThat(gate.evaluate(cohort, target.getId(), student).eligible()).isTrue();
        verify(projected).load(roadmap.getId());
    }

    private MockHttpServletRequestBuilder studentGate() {
        return get("/api/roadmap/courses/{courseId}/nodes/{nodeId}/eligibility", cohort, target.getId())
                .header("X-Principal-Type", "user")
                .header("X-User-Id", student.toString())
                .header("X-User-Roles", "STUDENT");
    }

    @Test
    void driverFailureUsesPostgresInsteadOfTreatingRulesAsEmpty() {
        when(counter.isActive(roadmap.getId())).thenReturn(true);
        when(projected.load(roadmap.getId())).thenThrow(new IllegalStateException("Neo4j unavailable"));
        assertThat(gate.evaluate(cohort, target.getId(), student).reason())
                .isEqualTo(GateReason.PREREQUISITE_PENDING);
    }

    private NodeEntity node(String name) {
        return nodeIn(section, name);
    }

    private NodeEntity nodeIn(SectionEntity owner, String name) {
        NodeEntity node = new NodeEntity();
        node.setSection(owner);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName(name);
        node.setChallengeId(UUID.randomUUID());
        return nodes.saveAndFlush(node);
    }

    private SectionEntity section(String name) {
        SectionEntity created = new SectionEntity();
        created.setRoadmap(roadmap);
        created.setName(name);
        return sections.saveAndFlush(created);
    }

    private static GraphSection graphSection(SectionEntity section, List<UUID> requirements) {
        GraphSection graph = new GraphSection();
        graph.setId(section.getId());
        graph.setVisible(true);
        graph.setGateRulesVersion(1);
        graph.setRequirementIds(requirements);
        return graph;
    }

    private static GraphNode graphNode(NodeEntity node, String ruleJson) {
        GraphNode graph = new GraphNode();
        graph.setId(node.getId());
        graph.setGateRulesVersion(1);
        if (ruleJson != null) {
            graph.setStoredRule(true);
            graph.setStoredRuleJson(ruleJson);
        }
        return graph;
    }

    private Neo4jStructure available(boolean withRequirement) {
        GraphSection unit = new GraphSection();
        unit.setGateRulesVersion(1);
        unit.setId(section.getId());
        unit.setVisible(true);
        GraphNode first = new GraphNode();
        first.setGateRulesVersion(1);
        first.setId(requirement.getId());
        GraphNode second = new GraphNode();
        second.setGateRulesVersion(1);
        second.setId(target.getId());
        second.setRequirementIds(withRequirement ? List.of(requirement.getId()) : List.of());
        Neo4jStructure graph = new Neo4jStructure(new Neo4jStructure.RoadmapData(roadmap.getId(), cohort,
                false, List.of()), List.of(unit), Map.of(unit.getId(), List.of(first, second)),
                Map.of(), List.of(), Map.of());
        when(counter.isActive(roadmap.getId())).thenReturn(true);
        when(projected.load(roadmap.getId())).thenReturn(Optional.of(graph));
        return graph;
    }
}
