package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-64.2 (HU-64): validación del roadmap y bajas que podan las aristas planas
 * que exigían lo que se va, con el editor real, H2 y la cadena de seguridad real.
 */
@SpringBootTest
@DisplayName("Validación de inicio, fin y camino")
class StructureValidationIntegrationTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private UUID course;

    private UUID roadmapId;

    private UUID basics;

    private UUID variables;

    private UUID loops;

    /** Nodo de recuperación del roadmap, para que la validación quede limpia (v1.13). */
    private UUID recovery;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(any(), any())).thenReturn(true);
        course = UUID.randomUUID();
        basics = graph.createSection(course, new SectionRequest("Fundamentos", 1)).id();
        roadmapId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
        variables = contentNode(graph, basics, "Variables", 1);
        loops = contentNode(graph, basics, "Bucles", 2);
        graph.addPrerequisite(loops, variables);
        recovery = recoveryChallenge(basics);
    }

    private UUID recoveryChallenge(UUID sectionId) {
        NodeRequest request = new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Recuperación", 3,
                UUID.randomUUID(), false, LivesPolicy.RECOVERY, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
        return graph.createNode(sectionId, request, false).id();
    }

    private static RequestPostProcessor as(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }

    // Lo que dejaban las bajas antes de T-64.2: la baja directa en la base no
    // pasa por el editor, igual que los datos viejos.
    private void removeBehindTheEditor(UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId).orElseThrow();
        node.softDelete();
        nodes.save(node);
    }

    @Nested
    @DisplayName("GET /validation")
    class Validation {

        @Test
        void aRoadmapBuiltWithTheEditorIsValid() throws Exception {
            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.roadmap_id").value(roadmapId.toString()))
                    .andExpect(jsonPath("$.data.valid").value(true))
                    .andExpect(jsonPath("$.data.problems").isEmpty());
        }

        @Test
        void aNodeLeftWithoutPathIsNamed() throws Exception {
            removeBehindTheEditor(variables);

            mvc.perform(get(API + "/courses/" + course + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.valid").value(false))
                    .andExpect(jsonPath("$.data.problems[0].code").value("node_without_path"))
                    .andExpect(jsonPath("$.data.problems[0].section_id").value(basics.toString()))
                    .andExpect(jsonPath("$.data.problems[0].node_id").value(loops.toString()))
                    .andExpect(jsonPath("$.data.problems[0].name").value("Bucles"));
        }

        @Test
        void aUnitThatLostItsEndIsStillValid() throws Exception {
            // El profesor puede borrar el inicio y el fin (HU-64): no son un problema.
            UUID end = graph.getRoadmap(course).sections().get(0).nodes().stream()
                    .filter(node -> node.data().type() == NodeType.END).findFirst().orElseThrow().id();
            removeBehindTheEditor(end);

            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(jsonPath("$.data.valid").value(true))
                    .andExpect(jsonPath("$.data.problems").isEmpty());
        }

        @Test
        void aRoadmapThatLostItsRecoveryNodeSaysSoForTheWholeRoadmap() throws Exception {
            removeBehindTheEditor(recovery);

            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.valid").value(false))
                    .andExpect(jsonPath("$.data.problems[0].code").value("missing_recovery"))
                    .andExpect(jsonPath("$.data.problems[0].section_id").doesNotExist())
                    .andExpect(jsonPath("$.data.problems[0].name").value("Roadmap principal"));
        }

        @Test
        void aRecoveryNodeOfAHiddenUnitDoesNotCount() throws Exception {
            // Ocultar la unidad deja la recuperación fuera del alcance del alumno: el gate
            // le responde 404, así que el aviso aparece igual que si no estuviera.
            SectionEntity unit = sections.findById(basics).orElseThrow();
            unit.setVisible(false);
            sections.save(unit);

            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.valid").value(false))
                    .andExpect(jsonPath("$.data.problems[0].code").value("missing_recovery"))
                    .andExpect(jsonPath("$.data.problems[0].section_id").doesNotExist());
        }

        @Test
        void aProfessorWhoIsNotTheOwnerIs403() throws Exception {
            when(ownership.isOwner(any(), any())).thenReturn(false);

            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isForbidden());
        }

        @Test
        void theAdminDoesNotNeedToOwnTheCourse() throws Exception {
            when(ownership.isOwner(any(), any())).thenReturn(false);

            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk());
        }

        @Test
        void withoutGatewayIdentityIs401() throws Exception {
            mvc.perform(get(API + "/roadmaps/" + roadmapId + "/validation"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("bajas")
    class Removals {

        @Test
        void deletingTheOnlyRequirementTakesItOutOfTheRuleAndKeepsTheDependent() throws Exception {
            mvc.perform(delete(API + "/nodes/" + variables).with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isNoContent());

            assertThat(nodes.findById(variables)).isEmpty();
            assertThat(nodes.findById(loops)).isPresent();
            assertThat(nodeResponse(loops).prerequisiteNodeIds()).doesNotContain(variables);
        }

        @Test
        void deletingAUnitTakesItOutOfWhatOtherUnitsRequired() {
            UUID structures = graph.createSection(course, new SectionRequest("Estructuras", 2)).id();
            UUID arrays = contentNode(graph, structures, "Arreglos", 1);
            graph.addPrerequisite(arrays, loops);

            addRecoveryOutsideBasics();
            graph.deleteSection(basics);

            assertThat(sections.findById(basics)).isEmpty();
            assertThat(nodes.findById(arrays)).isPresent();
            assertThat(nodeResponse(arrays).prerequisiteNodeIds()).doesNotContain(loops);
        }

        @Test
        void aStoredRuleStopsShowingTheLeafThatWasDeleted() {
            UUID extra = contentNode(graph, basics, "Extra", 3);
            UUID other = contentNode(graph, basics, "Otro", 4);
            graph.updateRules(loops, new RulesRequest(null, null, new RuleDto(PrerequisiteMode.AND, null,
                    List.of(leaf(variables),
                            new RuleDto(PrerequisiteMode.OR, null, List.of(leaf(extra), leaf(other)), null, null)),
                    null, null)));

            graph.deleteNode(variables);

            NodeResponse dependent = nodeResponse(loops);
            assertThat(nodes.findById(loops)).isPresent();
            assertThat(dependent.prerequisiteNodeIds()).doesNotContain(variables);
            assertThat(leavesOf(dependent.rule())).contains(extra, other).doesNotContain(variables);
        }

        @Test
        void aNodeRuleStopsShowingASectionThatWasDeleted() {
            UUID structures = graph.createSection(course, new SectionRequest("Estructuras", 2)).id();
            UUID arrays = contentNode(graph, structures, "Arreglos", 1);
            graph.updateRules(arrays, new RulesRequest(null, null, new RuleDto(PrerequisiteMode.AND, null,
                    List.of(new RuleDto(null, null, null, basics, RuleElementType.SECTION)), null, null)));

            addRecoveryOutsideBasics();
            graph.deleteSection(basics);

            assertThat(sections.findById(basics)).isEmpty();
            assertThat(nodes.findById(arrays)).isPresent();
            assertThat(nodeResponse(arrays).rule()).isNull();
        }

        @Test
        void deletingANodeAfterChangingWhatRequiresItIsAllowed() throws Exception {
            graph.deleteNode(loops);

            mvc.perform(delete(API + "/nodes/" + variables).with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isNoContent());
        }

        @Test
        void deletingAUnitWhoseTopicsOnlyRequireEachOtherIsAllowed() {
            addRecoveryOutsideBasics();
            graph.deleteSection(basics);

            assertThat(sections.findById(basics)).isEmpty();
        }
    }

    /** Deja una recuperación fuera de la unidad que se borra: la baja no puede llevarse la última. */
    private void addRecoveryOutsideBasics() {
        UUID other = graph.createSection(course, new SectionRequest("Otra", 99)).id();
        recoveryChallenge(other);
    }

    private NodeResponse nodeResponse(UUID nodeId) {
        return graph.getRoadmap(course).sections().stream()
                .flatMap(section -> section.nodes().stream())
                .filter(node -> node.id().equals(nodeId))
                .findFirst()
                .orElseThrow();
    }

    private static RuleDto leaf(UUID elementId) {
        return new RuleDto(null, null, null, elementId);
    }

    private static List<UUID> leavesOf(RuleDto rule) {
        if (rule == null) {
            return List.of();
        }
        if (rule.elementId() != null) {
            return List.of(rule.elementId());
        }
        return rule.operands().stream().flatMap(operand -> leavesOf(operand).stream()).toList();
    }
}
