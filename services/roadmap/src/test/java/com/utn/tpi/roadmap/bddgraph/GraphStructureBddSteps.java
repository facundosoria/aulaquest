package com.utn.tpi.roadmap.bddgraph;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.NodeOperand;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphRoadmapRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures.CombinedRule;
import com.utn.tpi.roadmap.graph.testing.RoadmapFixtures;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pasos de los escenarios de la estructura en Neo4j (HT-16, T-16.3): guardar y
 * leer una sección con REQUIRES, no duplicar al guardar dos veces, destrabar con
 * reglas combinadas y dejar de contar un requisito dado de baja. Desde T-18.1,
 * también que el esquema rechace ids repetidos, que una unidad exija otra y que
 * una relación informativa no bloquee. Corren contra el Neo4j de Testcontainers;
 * los nodos y las unidades se nombran como en el escenario.
 */
public class GraphStructureBddSteps {

    @Autowired
    private GraphSectionRepository sections;

    @Autowired
    private GraphNodeRepository nodes;

    @Autowired
    private Neo4jClient neo4j;

    @Autowired
    private GraphRoadmapRepository roadmaps;

    private final Map<String, GraphNode> byName = new HashMap<>();

    private GraphSection section;

    private NodeOperand lastRequires;

    private GraphSection read;

    private GraphRoadmap roadmap;

    private final Map<String, GraphSection> unitsByName = new HashMap<>();

    private String repeatedId;

    private DataAccessException rejection;

    @Before
    public void emptyGraph() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
        GraphNeo4jContainer.emptyGraph(neo4j);
    }

    @Dado("una sección {string} con el contenido {string} y el desafío {string}")
    public void aSectionWithContentAndChallenge(String sectionName, String content, String challenge) {
        section = GraphFixtures.section(sectionName);
        add(GraphFixtures.node(NodeType.CONTENT, content, 1));
        add(GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, challenge, 2));
    }

    @Dado("que {string} requiere {string}")
    public void requires(String requiring, String required) {
        GraphRule rule = GraphFixtures.rule(PrerequisiteMode.AND);
        lastRequires = GraphFixtures.requires(byName.get(required));
        rule.getNodeOperands().add(lastRequires);
        byName.get(requiring).setUnlockedBy(rule);
    }

    @Dado("que ese requisito está dado de baja")
    public void thatRequirementIsDeleted() {
        lastRequires.setDeletedAt(Instant.now());
    }

    @Dado("la unidad de ejemplo de T-16.4, donde el ejercicio requiere {string} y uno de los dos quizzes")
    public void theExampleUnit(String content) {
        CombinedRule example = GraphFixtures.combinedRule();
        section = example.section();
        section.getNodes().forEach(node -> byName.put(node.getName(), node));
        assertEquals(content, example.content().getName());
    }

    @Cuando("guardo la sección en Neo4j")
    public void saveTheSection() {
        sections.save(section);
    }

    @Cuando("guardo la sección en Neo4j y la vuelvo a leer")
    public void saveAndRead() {
        sections.save(section);
        read = sections.findById(section.getId()).orElseThrow();
    }

    @Cuando("guardo la sección en Neo4j {int} veces")
    public void saveSeveralTimes(int times) {
        for (int i = 0; i < times; i++) {
            sections.save(section);
        }
    }

    @Entonces("la sección tiene {int} nodos con los mismos ids")
    public void theSectionHasTheSameNodes(int expected) {
        Set<UUID> readIds = read.getNodes().stream().map(GraphNode::getId).collect(Collectors.toSet());
        Set<UUID> savedIds = section.getNodes().stream().map(GraphNode::getId).collect(Collectors.toSet());

        assertEquals(expected, readIds.size());
        assertEquals(savedIds, readIds);
    }

    @Entonces("{string} requiere {string} con una relación HAS_OPERAND")
    public void requiresThroughHasOperand(String requiring, String required) {
        long relationships = count("""
                MATCH (:Node {id: $requiring})-[:UNLOCKED_BY]->(:Rule)-[:HAS_OPERAND]->(:Node {id: $required})
                RETURN count(*)""", Map.of(
                "requiring", byName.get(requiring).getId().toString(),
                "required", byName.get(required).getId().toString()));

        assertEquals(1, relationships);
    }

    @Entonces("Neo4j tiene {int} sección, {int} nodos y {int} regla")
    public void neo4jHas(int sectionCount, int nodeCount, int ruleCount) {
        assertEquals(sectionCount, count("MATCH (s:Section) RETURN count(s)", Map.of()));
        assertEquals(nodeCount, count("MATCH (n:Node) RETURN count(n)", Map.of()));
        assertEquals(ruleCount, count("MATCH (r:Rule) RETURN count(r)", Map.of()));
    }

    @Entonces("{string} destraba {string}")
    public void unlocks(String required, String unlocked) {
        List<String> names = names(nodes.findUnlockedBy(byName.get(required).getId()));

        assertEquals(List.of(unlocked), names);
    }

    @Entonces("{string} requiere {string}, {string} y {string}")
    public void requiresThree(String requiring, String first, String second, String third) {
        List<String> names = names(nodes.findRequirementsOf(byName.get(requiring).getId()));

        assertEquals(List.of(first, second, third), names);
    }

    @Entonces("{string} no requiere nada")
    public void requiresNothing(String requiring) {
        assertTrue(nodes.findRequirementsOf(byName.get(requiring).getId()).isEmpty());
    }

    @Entonces("la relación sigue guardada en Neo4j")
    public void theRelationshipIsKept() {
        assertEquals(1, count("MATCH ()-[o:HAS_OPERAND {id: $id}]->() RETURN count(o)",
                Map.of("id", lastRequires.getId().toString())));
    }

    @Dado("que Neo4j ya tiene un nodo con un id dado")
    public void aNodeWithAGivenId() {
        repeatedId = UUID.randomUUID().toString();
        createNode(repeatedId);
    }

    @Cuando("creo otro nodo con el mismo id directamente en Neo4j")
    public void createTheSameIdAgain() {
        try {
            createNode(repeatedId);
        } catch (DataAccessException e) {
            rejection = e;
        }
    }

    @Entonces("Neo4j rechaza el segundo nodo")
    public void neo4jRejectsTheSecondNode() {
        assertNotNull(rejection, "El esquema debería rechazar un id repetido");
        assertEquals(1, count("MATCH (n:Node {id: $id}) RETURN count(n)", Map.of("id", repeatedId)));
    }

    @Dado("un roadmap con las unidades {string} y {string}")
    public void aRoadmapWithTwoUnits(String first, String second) {
        roadmap = RoadmapFixtures.roadmap(UUID.randomUUID(), true);
        for (String name : List.of(first, second)) {
            GraphSection unit = GraphFixtures.section(name);
            unit.setSortOrder(unitsByName.size() + 1);
            roadmap.getSections().add(unit);
            unitsByName.put(name, unit);
        }
    }

    @Dado("que la unidad {string} requiere la unidad {string}")
    public void unitRequiresUnit(String requiring, String required) {
        GraphRule rule = GraphFixtures.rule(PrerequisiteMode.AND);
        rule.getSectionOperands().add(RoadmapFixtures.requiresSection(unitsByName.get(required)));
        unitsByName.get(requiring).setUnlockedBy(rule);
    }

    @Dado("que {string} está relacionado con {string}")
    public void isRelatedTo(String from, String to) {
        byName.get(from).getRelatedTo().add(RoadmapFixtures.nodeRelation(byName.get(to)));
    }

    @Cuando("guardo el roadmap en Neo4j")
    public void saveTheRoadmap() {
        roadmaps.save(roadmap);
    }

    @Entonces("la unidad {string} requiere solo la unidad {string}")
    public void unitRequiresOnly(String requiring, String required) {
        List<String> names = sections.findRequirementsOf(unitsByName.get(requiring).getId()).stream()
                .map(GraphSection::getName).toList();

        assertEquals(List.of(required), names);
    }

    @Entonces("{string} tiene {int} relación RELATED_TO en Neo4j")
    public void hasRelatedTo(String name, int expected) {
        assertEquals(expected, count("MATCH (:Node {id: $id})-[r:RELATED_TO]->() RETURN count(r)",
                Map.of("id", byName.get(name).getId().toString())));
    }

    private void createNode(String id) {
        neo4j.query("CREATE (:Node {id: $id})").bind(id).to("id").run();
    }

    private void add(GraphNode node) {
        section.getNodes().add(node);
        byName.put(node.getName(), node);
    }

    private long count(String cypher, Map<String, Object> parameters) {
        return neo4j.query(cypher).bindAll(parameters).fetchAs(Long.class).one().orElseThrow();
    }

    private static List<String> names(List<GraphNode> graphNodes) {
        return graphNodes.stream().map(GraphNode::getName).toList();
    }
}
