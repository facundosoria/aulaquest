package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.read.Neo4jRoadmapReader;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphRoadmapRepository;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;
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
import java.util.stream.Collectors;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-18.3 (DEC-021): un roadmap armado con el editor real en Postgres (H2) se
 * copia entero a un Neo4j real de Testcontainers, y las consultas del módulo
 * graph responden lo mismo que el gate. Sin Docker, se salta.
 */
@DisplayName("RoadmapProjector con Neo4j")
class RoadmapProjectorNeo4jTest extends Neo4jSpringTest {

    /** La proyección se invoca explícitamente en estos tests. */
    @MockitoBean
    private GraphSyncTrigger syncTrigger;

    @Autowired
    private RoadmapProjector projector;

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private GraphRoadmapRepository graphRoadmaps;

    @Autowired
    private GraphNodeRepository graphNodes;

    @Autowired
    private Neo4jRoadmapReader graphReader;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
    }

    @Nested
    @DisplayName("copia")
    class Copy {

        @Test
        void copiesTheRoadmapWithItsUnitsAndNodesUnderTheSameIds() {
            assertThat(projector.project(roadmap.roadmapId())).isTrue();

            GraphRoadmap copied = graphRoadmaps.findById(roadmap.roadmapId()).orElseThrow();
            assertThat(copied.getCourseCohortId()).isEqualTo(roadmap.courseCohortId());
            assertThat(count("MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(s:Section) RETURN count(s)",
                    roadmap.roadmapId())).isEqualTo(2);
            assertThat(count("MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->()-[:HAS_NODE]->(n:Node) "
                    + "WHERE NOT (n.type IN ['START', 'END']) RETURN count(n)",
                    roadmap.roadmapId())).isEqualTo(2);
        }

        @Test
        void answersTheSameRequirementsAsTheGate() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());

            projector.project(roadmap.roadmapId());

            assertThat(graphNodes.findRequirementsOf(roadmap.loops())).extracting(GraphNode::getId)
                    .containsExactly(roadmap.variables());
            assertThat(graphNodes.findUnlockedBy(roadmap.variables())).extracting(GraphNode::getId)
                    .containsExactly(roadmap.loops());
        }

        @Test
        void copiesANestedRuleWithItsMinimumXp() {
            UUID functions = contentNode(graph, roadmap.firstSection(), "Funciones", 3);
            UUID exam = contentNode(graph, roadmap.firstSection(), "Parcial", 4);
            RuleDto tree = new RuleDto(PrerequisiteMode.AND, 200L, List.of(
                    new RuleDto(null, null, null, roadmap.variables()),
                    new RuleDto(PrerequisiteMode.OR, null, List.of(
                            new RuleDto(null, null, null, roadmap.loops()),
                            new RuleDto(null, null, null, functions)), null)), null);
            graph.updateRules(exam, new RulesRequest(null, null, tree));

            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (:Node {id: $id})-[:UNLOCKED_BY]->(r:Rule) WHERE r.minXp = 200 RETURN count(r)",
                    exam)).isEqualTo(1);
            assertThat(graphNodes.findRequirementsOf(exam)).extracting(GraphNode::getId)
                    .containsExactlyInAnyOrder(roadmap.variables(), roadmap.loops(), functions);
        }

        @Test
        void copiesTheTypedRelationsAndTheHiddenTypes() {
            relations.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));
            relations.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "part_of"));
            relations.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to"));

            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (:Node {id: $id})-[r:RELATED_TO]->(:Node) RETURN count(r)", roadmap.variables()))
                    .isEqualTo(1);
            assertThat(count("MATCH (:Section {id: $id})-[r:PART_OF]->(:Section) RETURN count(r)",
                    roadmap.firstSection())).isEqualTo(1);
            assertThat(graphRoadmaps.findById(roadmap.roadmapId()).orElseThrow().getHiddenRelationTypes())
                    .containsExactly(RelationType.BELONGS_TO);
        }
    }

    @Nested
    @DisplayName("zonas (T-58.2)")
    class Zones {

        private static final String ZONE_LINKS =
                "MATCH (:Section {id: $id})-[link:HAS_SUBSECTION]->(:Section) RETURN count(link)";

        @Test
        void hangsTheZoneFromItsUnitAndStillFromTheRoadmap() {
            UUID zone = zoneOf(roadmap.firstSection(), "Bosque de práctica");

            projector.project(roadmap.roadmapId());

            assertThat(count(ZONE_LINKS, roadmap.firstSection())).isEqualTo(1);
            assertThat(neo4j.query("MATCH (u:Section)-[:HAS_SUBSECTION]->(:Section {id: $id}) RETURN u.id")
                    .bind(zone.toString()).to("id").fetchAs(String.class).one())
                    .contains(roadmap.firstSection().toString());
            assertThat(count("MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(s:Section) RETURN count(s)",
                    roadmap.roadmapId())).isEqualTo(3);
        }

        @Test
        void copyingAgainDoesNotDuplicateTheZoneLink() {
            zoneOf(roadmap.firstSection(), "Bosque de práctica");

            projector.project(roadmap.roadmapId());
            projector.project(roadmap.roadmapId());
            projector.project(roadmap.roadmapId());

            assertThat(count(ZONE_LINKS, roadmap.firstSection())).isEqualTo(1);
        }

        @Test
        void aUnitWithoutZonesHasNoZoneLink() {
            zoneOf(roadmap.firstSection(), "Bosque de práctica");

            projector.project(roadmap.roadmapId());

            assertThat(count(ZONE_LINKS, roadmap.secondSection())).isZero();
        }

        @Test
        void aZoneRemovedInPostgresKeepsItsDeletionDateInNeo4j() {
            UUID zone = zoneOf(roadmap.firstSection(), "Bosque de práctica");
            projector.project(roadmap.roadmapId());

            graph.deleteSection(zone);
            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (z:Section {id: $id}) WHERE z.deletedAt IS NOT NULL RETURN count(z)", zone))
                    .isEqualTo(1);
        }

        @Test
        void aZoneLinkLeftFromAnotherUnitIsClearedByTheNextCopy() {
            UUID zone = zoneOf(roadmap.firstSection(), "Bosque de práctica");
            projector.project(roadmap.roadmapId());
            // Como si la zona se hubiera movido: queda en Neo4j una arista vieja de la otra unidad
            neo4j.query("""
                    MATCH (other:Section {id: $other}), (zone:Section {id: $zone})
                    CREATE (other)-[:HAS_SUBSECTION]->(zone)""")
                    .bindAll(Map.of("other", roadmap.secondSection().toString(), "zone", zone.toString()))
                    .run();

            projector.project(roadmap.roadmapId());

            assertThat(count(ZONE_LINKS, roadmap.secondSection())).isZero();
            assertThat(count(ZONE_LINKS, roadmap.firstSection())).isEqualTo(1);
        }

        private UUID zoneOf(UUID unit, String name) {
            return graph.createSection(roadmap.courseCohortId(), SectionRequest.subsection(name, 1, unit)).id();
        }
    }

    @Nested
    @DisplayName("idempotencia y bajas")
    class Idempotency {

        @Test
        void copyingTwiceLeavesTheSameGraph() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            projector.project(roadmap.roadmapId());
            long nodes = count("MATCH (n) RETURN count(n)", null);
            long relationships = count("MATCH ()-[r]->() RETURN count(r)", null);

            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (n) RETURN count(n)", null)).isEqualTo(nodes);
            assertThat(count("MATCH ()-[r]->() RETURN count(r)", null)).isEqualTo(relationships);
        }

        @Test
        void aNodeDeletedInPostgresStaysInItsUnitWithItsDeletionDate() {
            projector.project(roadmap.roadmapId());
            graph.deleteNode(roadmap.variables());

            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (n:Node {id: $id}) WHERE n.deletedAt IS NOT NULL RETURN count(n)",
                    roadmap.variables())).isEqualTo(1);
            assertThat(count("MATCH (:Section)-[:HAS_NODE]->(:Node {id: $id}) RETURN count(*)",
                    roadmap.variables())).isEqualTo(1);
            assertThat(count("MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->()-[:HAS_NODE]->(n:Node) "
                    + "WHERE n.deletedAt IS NULL AND NOT (n.type IN ['START', 'END']) RETURN count(n)",
                    roadmap.roadmapId())).isEqualTo(1);
        }

        // La baja lógica se bindea como temporal, no como texto: si no, la
        // lectura de Neo4j no puede mapear deletedAt a Instant y cae a Postgres.
        @Test
        void aDeletedNodeAndUnitCanStillBeReadFromNeo4j() {
            UUID zone = graph.createSection(roadmap.courseCohortId(),
                    SectionRequest.subsection("Bosque de práctica", 1, roadmap.firstSection())).id();
            projector.project(roadmap.roadmapId());
            graph.deleteNode(roadmap.variables());
            graph.deleteSection(zone);

            assertThat(projector.project(roadmap.roadmapId())).isTrue();

            RoadmapResponse response = graphReader.roadmap(roadmap.roadmapId());

            assertThat(response.sections()).extracting(SectionResponse::id).doesNotContain(zone);
            assertThat(response.sections()).flatExtracting(SectionResponse::nodes)
                    .extracting(node -> node.id()).doesNotContain(roadmap.variables());
        }

        @Test
        void aChangedRuleLeavesNoOldRuleBehind() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            projector.project(roadmap.roadmapId());

            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.AND, List.of()));
            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (r:Rule) RETURN count(r)", null)).isZero();
            assertThat(graphNodes.findRequirementsOf(roadmap.loops())).isEmpty();
        }

        // T-18.2: si un nodo con regla desaparece de Neo4j sin pasar por
        // Postgres, su grupo queda huérfano con sus aristas; la copia siguiente
        // tiene que poder rearmarlo con los mismos ids derivados.
        @Test
        void aNodeWithARuleLostOnlyInNeo4jIsRebuiltWithItsRule() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            projector.project(roadmap.roadmapId());
            neo4j.query("MATCH (n:Node {id: $id}) DETACH DELETE n").bind(roadmap.loops().toString()).to("id").run();

            assertThat(projector.project(roadmap.roadmapId())).isTrue();

            assertThat(graphNodes.findRequirementsOf(roadmap.loops())).extracting(GraphNode::getId)
                    .containsExactly(roadmap.variables());
            assertThat(count("MATCH (r:Rule) RETURN count(r)", null)).isEqualTo(1);
        }

        @Test
        void aRoadmapThatIsNotInPostgresIsNotCopied() {
            assertThat(projector.project(UUID.randomUUID())).isFalse();
            assertThat(count("MATCH (r:Roadmap) RETURN count(r)", null)).isZero();
        }
    }

    @Nested
    @DisplayName("movimientos entre unidades")
    class Moves {

        @Test
        void aNodeMovedToAnotherUnitKeepsOnlyItsNewMembership() {
            projector.project(roadmap.roadmapId());

            graph.moveNode(roadmap.variables(), roadmap.secondSection(), null);
            projector.project(roadmap.roadmapId());

            assertThat(count("MATCH (:Section)-[link:HAS_NODE]->(:Node {id: $id}) RETURN count(link)",
                    roadmap.variables())).isEqualTo(1);
            assertThat(countFor("MATCH (:Section {id: $section})-[:HAS_NODE]->(:Node {id: $node}) "
                    + "RETURN count(*)", Map.of("section", roadmap.secondSection(), "node", roadmap.variables())))
                    .isEqualTo(1);
            assertThat(countFor("MATCH (:Section {id: $section})-[:HAS_NODE]->(:Node {id: $node}) "
                    + "RETURN count(*)", Map.of("section", roadmap.firstSection(), "node", roadmap.variables())))
                    .isZero();

            RoadmapResponse response = graphReader.roadmap(roadmap.roadmapId());
            assertThat(sectionOf(response, roadmap.secondSection()).nodes())
                    .extracting(node -> node.id()).contains(roadmap.variables());
            assertThat(sectionOf(response, roadmap.firstSection()).nodes())
                    .extracting(node -> node.id()).doesNotContain(roadmap.variables());
        }

        private static SectionResponse sectionOf(RoadmapResponse response, UUID sectionId) {
            return response.sections().stream().filter(section -> section.id().equals(sectionId))
                    .findFirst().orElseThrow();
        }
    }

    private long count(String cypher, UUID id) {
        return neo4j.query(cypher)
                .bindAll(id == null ? Map.of() : Map.of("id", id.toString()))
                .fetchAs(Long.class).one().orElseThrow();
    }

    private long countFor(String cypher, Map<String, UUID> ids) {
        return neo4j.query(cypher)
                .bindAll(ids.entrySet().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().toString())))
                .fetchAs(Long.class).one().orElseThrow();
    }
}
