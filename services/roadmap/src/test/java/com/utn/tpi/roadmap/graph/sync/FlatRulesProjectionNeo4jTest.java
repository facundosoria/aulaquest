package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-18.6: la copia lleva a Neo4j la forma plana de las reglas (modo, lista
 * cruda, aristas con su id) y el orden de los operandos, con el editor real
 * en H2 y un Neo4j de Testcontainers. Sin Docker, se salta.
 */
@DisplayName("Copia de la forma plana a Neo4j")
class FlatRulesProjectionNeo4jTest extends Neo4jSpringTest {

    /** La proyección se invoca explícitamente en estos tests. */
    @MockitoBean
    private GraphSyncTrigger syncTrigger;

    @Autowired
    private RoadmapProjector projector;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodePrerequisiteRepository nodePrerequisites;

    @Autowired
    private SectionPrerequisiteRepository sectionPrerequisites;

    @Autowired
    private NodeRepository nodeRows;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
    }

    private Map<String, Object> nodeProperties(UUID nodeId) {
        return neo4j.query("MATCH (n:Node {id: $id}) RETURN n.prerequisiteMode AS mode, n.storedRule AS stored")
                .bind(nodeId.toString()).to("id")
                .fetch().one().orElseThrow();
    }

    // Un requisito hacia un nodo borrado sólo queda en los datos viejos: desde
    // T-64.2 el editor rechaza esa baja, así que se da de baja en la base.
    private void removeBehindTheEditor(UUID nodeId) {
        NodeEntity node = nodeRows.findById(nodeId).orElseThrow();
        node.softDelete();
        nodeRows.save(node);
    }

    private List<String> requirementsOf(UUID ownerId) {
        Object stored = neo4j.query("MATCH (piece {id: $id}) RETURN piece.requirementIds AS ids")
                .bind(ownerId.toString()).to("id")
                .fetch().one().orElseThrow().get("ids");
        return ((List<?>) stored).stream().map(String::valueOf).toList();
    }

    private List<String> flatEdgeIds(UUID ownerId) {
        return List.copyOf(neo4j.query("MATCH ({id: $id})-[edge:FLAT_PREREQUISITE]->() RETURN edge.id")
                .bind(ownerId.toString()).to("id")
                .fetchAs(String.class).all());
    }

    @Nested
    @DisplayName("lista plana")
    class FlatList {

        @Test
        void copiesTheModeTheRawListAndTheEdgeWithItsPostgresId() {
            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.OR,
                    List.of(roadmap.variables()), null));

            projector.project(roadmap.roadmapId());

            Map<String, Object> loops = nodeProperties(roadmap.loops());
            assertThat(loops.get("mode")).isEqualTo("OR");
            assertThat(loops.get("stored")).isEqualTo(false);
            assertThat(requirementsOf(roadmap.loops())).containsExactly(roadmap.variables().toString());
            UUID edgeId = nodePrerequisites.findByNodeId(roadmap.loops()).get(0).getId();
            assertThat(flatEdgeIds(roadmap.loops())).containsExactly(edgeId.toString());
        }

        @Test
        void aRemovedRequirementStaysInTheRawListButLosesItsEdge() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            removeBehindTheEditor(roadmap.variables());

            projector.project(roadmap.roadmapId());

            assertThat(requirementsOf(roadmap.loops())).containsExactly(roadmap.variables().toString());
            assertThat(flatEdgeIds(roadmap.loops())).isEmpty();
        }

        @Test
        void copyingTwiceLeavesOneEdgePerFlatPrerequisite() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());

            projector.project(roadmap.roadmapId());
            projector.project(roadmap.roadmapId());

            assertThat(flatEdgeIds(roadmap.loops())).hasSize(1);
        }

        @Test
        void copiesAUnitRequirementBetweenUnits() {
            graph.updateSectionRules(roadmap.secondSection(),
                    new SectionRulesRequest(PrerequisiteMode.AND, List.of(roadmap.firstSection()), null));

            projector.project(roadmap.roadmapId());

            UUID edgeId = sectionPrerequisites.findBySectionId(roadmap.secondSection()).get(0).getId();
            assertThat(flatEdgeIds(roadmap.secondSection())).containsExactly(edgeId.toString());
            assertThat(requirementsOf(roadmap.secondSection())).containsExactly(roadmap.firstSection().toString());
        }
    }

    @Nested
    @DisplayName("árbol guardado")
    class StoredTree {

        @Test
        void marksTheNodeAndNumbersTheOperandsInTheirSavedOrder() {
            UUID functions = contentNode(graph, roadmap.firstSection(), "Funciones", 3);
            UUID review = contentNode(graph, roadmap.firstSection(), "Repaso", 4);
            UUID exam = contentNode(graph, roadmap.firstSection(), "Parcial", 5);
            RuleDto tree = new RuleDto(PrerequisiteMode.AND, null, List.of(
                    new RuleDto(null, null, null, roadmap.variables()),
                    new RuleDto(PrerequisiteMode.OR, null, List.of(
                            new RuleDto(null, null, null, roadmap.loops()),
                            new RuleDto(null, null, null, functions)), null),
                    new RuleDto(null, null, null, review)), null);
            graph.updateRules(exam, new RulesRequest(null, null, tree));

            projector.project(roadmap.roadmapId());

            assertThat(nodeProperties(exam).get("stored")).isEqualTo(true);
            assertThat(neo4j.query("MATCH (:Node {id: $id})-[:UNLOCKED_BY]->(:Rule)-[operand:HAS_OPERAND]->() "
                            + "RETURN operand.position ORDER BY operand.position")
                    .bind(exam.toString()).to("id")
                    .fetchAs(Long.class).all()).containsExactly(0L, 1L, 2L);
        }
    }
}
