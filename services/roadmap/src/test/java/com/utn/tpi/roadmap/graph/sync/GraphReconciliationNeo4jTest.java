package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapDifference;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * T-18.2 (DEC-021): reconstruir dos veces deja el mismo grafo, un Neo4j vacío
 * se rearma igual y un roadmap desfasado a propósito se detecta y se marca.
 * Contra un Neo4j real de Testcontainers; sin Docker, se salta.
 */
// Rebuilds must only traverse this fixture, not roadmaps left by other test contexts.
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:graph-reconciliation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.features.graph-sync.retry-delay-ms=3600000",
    "app.features.graph-sync.reconcile-delay-ms=3600000",
    "app.features.graph-sync.retry-initial-delay-ms=3600000",
    // H2 aislada para evitar que rebuildAll y reconcile procesen roadmaps de otros tests.
    "spring.datasource.url=jdbc:h2:mem:roadmap-reconcile;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@DisplayName("GraphReconciliation con Neo4j")
class GraphReconciliationNeo4jTest {

    /** Piezas del roadmap y sus aristas, en texto ordenado, para comparar dos grafos. */
    private static final String PIECES = """
            MATCH (:Roadmap {id: $id})-[*0..8]->(piece)
            RETURN DISTINCT labels(piece)[0] + ':' + coalesce(piece.id, '') + ':' + coalesce(piece.name, '')
                + ':' + coalesce(toString(piece.deletedAt), '') AS piece
            ORDER BY piece""";

    /** Aristas del roadmap, en texto ordenado. */
    private static final String EDGES = """
            MATCH path = (:Roadmap {id: $id})-[*1..8]->()
            UNWIND relationships(path) AS edge
            WITH DISTINCT edge
            RETURN type(edge) + ':' + coalesce(startNode(edge).id, '') + '->' + coalesce(endNode(edge).id, '')
            AS edge ORDER BY edge""";

    @Autowired
    private GraphReconciliation reconciliation;

    @Autowired
    private GraphSyncMarks marks;

    @Autowired
    private GraphSyncTrigger trigger;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodeRows;

    @Autowired
    private Neo4jClient neo4j;

    /** Las copias inmediatas de T-18.3 no corren: cada caso copia a mano. */
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR)
    private TaskExecutor immediateCopies;

    private TwoUnits roadmap;

    /** Nodo con la regla compuesta del caso base. */
    private UUID functions;

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        GraphNeo4jContainer.register(registry);
    }

    @BeforeAll
    static void requireDocker() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
    }

    // Un roadmap con regla plana, árbol anidado con XP mínimo, regla de unidad
    // y una relación informativa: todas las piezas que copia el proyector.
    @BeforeEach
    void setUp() {
        GraphNeo4jContainer.emptyGraph(neo4j);
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
        functions = contentNode(graph, roadmap.firstSection(), "Funciones", 3);
        graph.addPrerequisite(roadmap.loops(), roadmap.variables());
        graph.updateRules(functions, new RulesRequest(null, null, new RuleDto(PrerequisiteMode.AND, 50L, List.of(
                new RuleDto(null, null, null, roadmap.variables()),
                new RuleDto(PrerequisiteMode.OR, null, List.of(new RuleDto(null, null, null, roadmap.loops())),
                        null)), null)), null);
        graph.updateSectionRules(roadmap.secondSection(),
                new SectionRulesRequest(PrerequisiteMode.AND, List.of(roadmap.firstSection())));
        relations.create(roadmap.roadmapId(), relation(roadmap.variables(), functions, "related_to"));
    }

    @Test
    void rebuildingTwiceLeavesTheSameGraph() {
        GraphReport first = reconciliation.rebuildAll();
        List<String> pieces = dump(PIECES);
        List<String> edges = dump(EDGES);

        GraphReport second = reconciliation.rebuildAll();

        assertThat(dump(PIECES)).isEqualTo(pieces);
        assertThat(dump(EDGES)).isEqualTo(edges);
        assertThat(pieces).anyMatch(piece -> piece.startsWith("Rule:"));
        assertThatOurRoadmapMatches(first);
        assertThatOurRoadmapMatches(second);
    }

    @Test
    void rebuildsAnEmptyNeo4jExactlyTheSame() {
        reconciliation.rebuildAll();
        List<String> pieces = dump(PIECES);
        List<String> edges = dump(EDGES);

        GraphNeo4jContainer.emptyGraph(neo4j);
        assertThat(dump(PIECES)).isEmpty();
        GraphReport report = reconciliation.rebuildAll();

        assertThat(dump(PIECES)).isEqualTo(pieces);
        assertThat(dump(EDGES)).isEqualTo(edges);
        assertThatOurRoadmapMatches(report);
    }

    @Test
    void reconcileDetectsAndMarksARoadmapChangedOnPurpose() {
        reconciliation.rebuildAll();
        marks.clear(marks.of(roadmap.roadmapId()).orElseThrow());
        neo4j.query("MATCH (node:Node {id: $id}) DETACH DELETE node").bind(roadmap.loops().toString()).to("id").run();

        GraphReport report = reconciliation.reconcile();

        assertThat(report.different()).filteredOn(difference -> difference.roadmapId().equals(roadmap.roadmapId()))
                .singleElement().extracting(RoadmapDifference::differences).asList()
                .contains("faltan nodos: " + roadmap.loops());
        assertThat(report.markedAgain()).contains(roadmap.roadmapId());
        assertThat(marks.of(roadmap.roadmapId())).isPresent();
    }

    @Test
    void reconcileDetectsANodeMovedToAnotherUnitAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        marks.of(roadmap.roadmapId()).ifPresent(marks::clear);
        graph.moveNode(roadmap.variables(), roadmap.secondSection(), null);

        GraphReport report = reconciliation.reconcile();

        assertThat(report.different()).filteredOn(difference -> difference.roadmapId().equals(roadmap.roadmapId()))
                .singleElement().satisfies(difference -> assertThat(difference.differences())
                        .anyMatch(text -> text.startsWith("nodos en otra unidad: " + roadmap.variables())));
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void theNextRebuildFixesTheChangedRoadmap() {
        reconciliation.rebuildAll();
        neo4j.query("MATCH (node:Node {id: $id}) DETACH DELETE node").bind(roadmap.loops().toString()).to("id").run();

        assertThatOurRoadmapMatches(reconciliation.rebuildAll());
        assertThat(reconciliation.reconcile().different()).noneMatch(difference ->
                difference.roadmapId().equals(roadmap.roadmapId()));
    }

    // Un UPDATE nativo no pasa por el listener de T-18.3: no deja marca.
    @Test
    void aRoadmapRemovedOnlyInPostgresIsDetectedMarkedAndRemovedInNeo4j() {
        reconciliation.rebuildAll();
        marks.of(roadmap.roadmapId()).ifPresent(marks::clear);
        jdbc.update("UPDATE roadmap SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", roadmap.roadmapId());

        GraphReport report = reconciliation.reconcile();

        assertThat(report.different()).filteredOn(difference -> difference.roadmapId().equals(roadmap.roadmapId()))
                .singleElement().extracting(RoadmapDifference::differences).asList()
                .containsExactly("el roadmap está dado de baja en Postgres y sigue vigente en Neo4j");
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThat(reconciliation.reconcile().different()).noneMatch(difference ->
                difference.roadmapId().equals(roadmap.roadmapId()));
        assertThat(neo4j.query("MATCH (r:Roadmap {id: $id}) WHERE r.deletedAt IS NOT NULL RETURN count(r)")
                .bind(roadmap.roadmapId().toString()).to("id").fetchAs(Long.class).one().orElseThrow())
                .isEqualTo(1L);
    }

    @Test
    void aRoadmapWithZonesRebuildsTheSameAndMatches() {
        UUID zone = graph.createSection(roadmap.courseCohortId(),
                SectionRequest.subsection("Bosque de práctica", 1, roadmap.firstSection())).id();
        contentNode(graph, zone, "Práctica de if", 1);

        GraphReport first = reconciliation.rebuildAll();
        List<String> edges = dump(EDGES);
        GraphReport second = reconciliation.rebuildAll();

        assertThat(dump(EDGES)).isEqualTo(edges)
                .containsOnlyOnce("HAS_SUBSECTION:" + roadmap.firstSection() + "->" + zone);
        assertThatOurRoadmapMatches(first);
        assertThatOurRoadmapMatches(second);
        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    // Un grafo copiado antes de HAS_SUBSECTION: tiene la zona pero no su arista
    @Test
    void aGraphWithoutItsZoneLinkIsDetectedAndTheNextCopyCompletesIt() {
        UUID zone = graph.createSection(roadmap.courseCohortId(),
                SectionRequest.subsection("Bosque de práctica", 1, roadmap.firstSection())).id();
        reconciliation.rebuildAll();
        marks.of(roadmap.roadmapId()).ifPresent(marks::clear);
        neo4j.query("MATCH (:Section)-[link:HAS_SUBSECTION]->(:Section {id: $zone}) DELETE link")
                .bind(zone.toString()).to("zone").run();

        GraphReport report = reconciliation.reconcile();

        assertThat(report.different()).filteredOn(difference -> difference.roadmapId().equals(roadmap.roadmapId()))
                .singleElement().extracting(RoadmapDifference::differences).asList()
                .contains("zonas dentro de su unidad: se esperaban 1 y hay 0",
                        "unidad " + zone + ": campo \"parentSectionId\" esperado "
                                + roadmap.firstSection() + " y hay <null>");
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThat(dump(EDGES)).contains("HAS_SUBSECTION:" + roadmap.firstSection() + "->" + zone);
        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void anUnchangedGraphMatchesWithoutFalsePositives() {
        reconciliation.rebuildAll();

        GraphReport report = reconciliation.reconcile();

        assertThatOurRoadmapMatches(report);
        assertThat(report.different()).noneMatch(difference -> difference.roadmapId().equals(roadmap.roadmapId()));
    }

    @Test
    void anUnchangedGraphWithHiddenRelationTypesMatches() {
        relations.replaceHiddenTypes(roadmap.roadmapId(), List.of("part_of", "belongs_to"));

        GraphReport report = reconciliation.rebuildAll();

        assertThatOurRoadmapMatches(report);
        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void anUnchangedGraphWithWindowsAndNodeFieldsMatches() {
        Instant from = Instant.parse("2026-03-01T00:00:00Z");
        Instant until = Instant.parse("2026-06-30T23:59:59Z");
        SectionEntity unit = sections.findById(roadmap.firstSection()).orElseThrow();
        unit.setAvailableFrom(from);
        unit.setAvailableUntil(until);
        sections.save(unit);
        NodeEntity node = nodeRows.findById(functions).orElseThrow();
        node.setAvailableFrom(from);
        node.setAvailableUntil(until);
        node.setAllowedRetries(3);
        node.setTimeLimitMinutes(45);
        node.setAllowedItemEffects("ABSORB_FAILURE,XP_MULTIPLIER");
        node.setUsesAi(true);
        node.setMandatory(false);
        nodeRows.save(node);

        GraphReport report = reconciliation.rebuildAll();

        assertThatOurRoadmapMatches(report);
        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void reconcileDetectsARelationWithAnotherTypeAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        forgetMarks();
        String relationId = neo4j.query("""
                MATCH (:Node {id: $source})-[link:RELATED_TO]->(:Node {id: $target})
                RETURN link.id AS id""")
                .bindAll(Map.of("source", roadmap.variables().toString(), "target", functions.toString()))
                .fetchAs(String.class).one().orElseThrow();
        neo4j.query("""
                MATCH (source:Node {id: $source})-[old:RELATED_TO]->(target:Node {id: $target})
                CREATE (source)-[fresh:RECOMMENDS]->(target)
                SET fresh = properties(old)
                DELETE old""")
                .bindAll(Map.of("source", roadmap.variables().toString(), "target", functions.toString())).run();

        List<String> differences = differencesOf(reconciliation.reconcile());

        assertThat(differences).contains("relación de nodo " + relationId
                + ": campo \"type\" esperado RELATED_TO y hay RECOMMENDS");
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void reconcileDetectsAWrongRuleOperatorAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        forgetMarks();
        neo4j.query("MATCH (:Node {id: $id})-[:UNLOCKED_BY]->(rule:Rule) SET rule.op = 'OR'")
                .bind(functions.toString()).to("id").run();

        List<String> differences = differencesOf(reconciliation.reconcile());

        assertThat(differences).anyMatch(text -> text.startsWith("regla de nodo " + functions)
                && text.contains("campo \"op\"") && text.contains("AND") && text.contains("OR"));
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void reconcileDetectsOperandsOutOfOrderAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        forgetMarks();
        neo4j.query("""
                MATCH (:Node {id: $id})-[:UNLOCKED_BY]->(root:Rule)-[operand:HAS_OPERAND]->()
                SET operand.position = CASE WHEN coalesce(operand.position, 0) = 0 THEN 1 ELSE 0 END""")
                .bind(functions.toString()).to("id").run();

        List<String> differences = differencesOf(reconciliation.reconcile());

        assertThat(differences).anyMatch(text -> text.startsWith("regla de nodo " + functions)
                && text.contains("campo \"operands\""));
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void reconcileDetectsAChangedNodePropertyAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        forgetMarks();
        neo4j.query("MATCH (node:Node {id: $id}) SET node.usesAi = true")
                .bind(functions.toString()).to("id").run();

        List<String> differences = differencesOf(reconciliation.reconcile());

        assertThat(differences).contains("nodo " + functions
                + ": campo \"usesAi\" esperado <null> y hay true");
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    @Test
    void reconcileDetectsWrongHiddenRelationTypesAndTheNextCopyFixesIt() {
        reconciliation.rebuildAll();
        forgetMarks();
        neo4j.query("MATCH (roadmap:Roadmap {id: $id}) SET roadmap.hiddenRelationTypes = ['BELONGS_TO']")
                .bind(roadmap.roadmapId().toString()).to("id").run();

        List<String> differences = differencesOf(reconciliation.reconcile());

        assertThat(differences).contains(
                "roadmap: campo \"hiddenRelationTypes\" esperado [] y hay [BELONGS_TO]");
        assertThat(marks.of(roadmap.roadmapId())).isPresent();

        trigger.syncNow(roadmap.roadmapId());

        assertThatOurRoadmapMatches(reconciliation.reconcile());
    }

    private void forgetMarks() {
        marks.of(roadmap.roadmapId()).ifPresent(marks::clear);
    }

    private List<String> differencesOf(GraphReport report) {
        return report.different().stream().filter(difference -> difference.roadmapId().equals(roadmap.roadmapId()))
                .findFirst().map(RoadmapDifference::differences).orElseGet(List::of);
    }

    private void assertThatOurRoadmapMatches(GraphReport report) {
        assertThat(report.different()).noneMatch(difference -> difference.roadmapId().equals(roadmap.roadmapId()));
        assertThat(report.failures()).noneMatch(failure -> failure.roadmapId().equals(roadmap.roadmapId()));
        assertThat(report.matching()).isPositive();
    }

    private List<String> dump(String cypher) {
        return List.copyOf(neo4j.query(cypher).bind(roadmap.roadmapId().toString()).to("id")
                .fetchAs(String.class).all());
    }
}
