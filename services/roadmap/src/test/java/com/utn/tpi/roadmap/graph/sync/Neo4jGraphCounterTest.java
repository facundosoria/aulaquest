package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-18.2: lo que Neo4j tiene vigente de un roadmap recién proyectado coincide
 * con lo que el mapper dice que tiene que haber. Sin Docker, se salta.
 */
@DisplayName("Neo4jGraphCounter con Neo4j")
class Neo4jGraphCounterTest extends Neo4jSpringTest {

    /** El test proyecta explícitamente; evita una segunda proyección asíncrona. */
    @MockitoBean
    private GraphSyncTrigger syncTrigger;

    @Autowired
    private Neo4jGraphCounter counter;

    @Autowired
    private RoadmapProjector projector;

    @Autowired
    private RoadmapStructureReader reader;

    @Autowired
    private RoadmapGraphMapper mapper;

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodeRepository nodeRows;

    @Autowired
    private JdbcTemplate jdbc;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
    }

    // Un requisito hacia un nodo borrado sólo queda en los datos viejos: desde
    // T-64.2 el editor rechaza esa baja, así que se da de baja en la base.
    private void removeBehindTheEditor(UUID nodeId) {
        NodeEntity node = nodeRows.findById(nodeId).orElseThrow();
        node.softDelete();
        nodeRows.save(node);
    }

    // Cada unidad nueva trae su inicio y su fin (HU-64, siempre activos desde
    // que se quitó el flag): las aserciones sobre temas los dejan afuera.
    private Set<UUID> topics(Collection<UUID> nodeIds) {
        return nodeIds.stream()
                .filter(id -> !nodeRows.findById(id).orElseThrow().getType().isBoundary())
                .collect(Collectors.toSet());
    }

    private GraphCounts expected() {
        return GraphCounts.expected(mapper.map(reader.read(roadmap.roadmapId()).orElseThrow()));
    }

    @Test
    void anEmptyNeo4jHasNothingOfTheRoadmap() {
        GraphCounts actual = counter.actual(roadmap.roadmapId());

        assertThat(actual.sectionIds()).isEmpty();
        assertThat(actual.nodeIds()).isEmpty();
        assertThat(actual.rules()).isZero();
        assertThat(actual.relations()).isZero();
    }

    @Test
    void aProjectedRoadmapCountsWhatTheMapperExpects() {
        projector.project(roadmap.roadmapId());

        GraphCounts actual = counter.actual(roadmap.roadmapId());

        assertThat(actual).isEqualTo(expected());
        assertThat(actual.sectionIds()).containsExactlyInAnyOrder(roadmap.firstSection(), roadmap.secondSection());
        assertThat(topics(actual.nodeIds())).containsExactlyInAnyOrder(roadmap.variables(), roadmap.loops());
    }

    @Test
    void countsNestedRulesAndInformativeRelations() {
        UUID functions = contentNode(graph, roadmap.firstSection(), "Funciones", 3);
        graph.addPrerequisite(roadmap.loops(), roadmap.variables());
        graph.updateRules(functions, new RulesRequest(PrerequisiteMode.OR,
                List.of(roadmap.variables(), roadmap.loops())), null);
        relations.create(roadmap.roadmapId(), relation(roadmap.variables(), functions, "related_to"));
        projector.project(roadmap.roadmapId());

        GraphCounts actual = counter.actual(roadmap.roadmapId());

        assertThat(actual).isEqualTo(expected());
        assertThat(actual.rules()).isEqualTo(2);
        assertThat(actual.relations()).isEqualTo(1);
    }

    @Test
    void countsTheFlatPrerequisitesBetweenActivePieces() {
        graph.addPrerequisite(roadmap.loops(), roadmap.variables());
        graph.updateSectionRules(roadmap.secondSection(),
                new SectionRulesRequest(PrerequisiteMode.AND, List.of(roadmap.firstSection()), null));
        projector.project(roadmap.roadmapId());

        GraphCounts actual = counter.actual(roadmap.roadmapId());

        assertThat(actual.flatPrerequisites()).isEqualTo(2);
        assertThat(actual).isEqualTo(expected());
    }

    @Test
    void aFlatPrerequisiteToARemovedNodeDoesNotCount() {
        graph.addPrerequisite(roadmap.loops(), roadmap.variables());
        removeBehindTheEditor(roadmap.variables());
        projector.project(roadmap.roadmapId());

        assertThat(counter.actual(roadmap.roadmapId()).flatPrerequisites()).isZero();
        assertThat(counter.actual(roadmap.roadmapId())).isEqualTo(expected());
    }

    @Test
    void aFlatPrerequisiteLostOnlyInNeo4jShowsUpAsADifference() {
        graph.addPrerequisite(roadmap.loops(), roadmap.variables());
        projector.project(roadmap.roadmapId());
        neo4j.query("MATCH ()-[flat:FLAT_PREREQUISITE]->() DELETE flat").run();

        RoadmapComparison comparison = new RoadmapComparison(roadmap.roadmapId(), expected(),
                counter.actual(roadmap.roadmapId()));

        assertThat(comparison.differences()).containsExactly("aristas planas: se esperaban 1 y hay 0");
    }

    @Test
    void aRemovedNodeNoLongerCounts() {
        projector.project(roadmap.roadmapId());
        graph.deleteNode(roadmap.loops());

        projector.project(roadmap.roadmapId());

        assertThat(topics(counter.actual(roadmap.roadmapId()).nodeIds())).containsExactly(roadmap.variables());
        assertThat(counter.actual(roadmap.roadmapId())).isEqualTo(expected());
    }

    @Test
    void aProjectedRoadmapIsActive() {
        projector.project(roadmap.roadmapId());

        assertThat(counter.isActive(roadmap.roadmapId())).isTrue();
    }

    @Test
    void aRoadmapRemovedInPostgresStopsBeingActiveOnceCopied() {
        projector.project(roadmap.roadmapId());
        jdbc.update("UPDATE roadmap SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", roadmap.roadmapId());

        projector.project(roadmap.roadmapId());

        assertThat(counter.isActive(roadmap.roadmapId())).isFalse();
    }

    @Test
    void aRoadmapThatWasNeverProjectedIsNotActive() {
        assertThat(counter.isActive(roadmap.roadmapId())).isFalse();
    }

    @Test
    void aRoadmapThatWasNeverProjectedIsEmpty() {
        assertThat(counter.actual(UUID.randomUUID()).sectionIds()).isEmpty();
    }
}
