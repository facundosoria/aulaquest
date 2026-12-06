package com.utn.tpi.roadmap.bddgraph;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures;
import com.utn.tpi.roadmap.graph.testing.RoadmapFixtures;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pasos de los escenarios de las relaciones con tipo (HU-65, T-65.1): una
 * relación informativa no bloquea, requires sí, y un tipo fuera del catálogo se
 * rechaza. Los tipos se escriben como viajan en la API (snake_case) y los nodos
 * se nombran como en el escenario. Corren contra el Neo4j de Testcontainers.
 */
public class TypedRelationsBddSteps {

    @Autowired
    private GraphSectionRepository sections;

    @Autowired
    private GraphNodeRepository nodes;

    @Autowired
    private Neo4jClient neo4j;

    private final Map<String, GraphNode> byName = new HashMap<>();

    private GraphSection unit;

    private GraphNode from;

    private GraphNode to;

    private IllegalArgumentException rejection;

    @Before
    public void emptyGraph() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
        GraphNeo4jContainer.emptyGraph(neo4j);
    }

    @Dado("los nodos {string} y {string} de una misma unidad")
    public void twoNodesOfTheSameUnit(String first, String second) {
        unit = GraphFixtures.section("Unidad 1");
        for (String name : List.of(first, second)) {
            GraphNode node = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, name, byName.size() + 1);
            unit.getNodes().add(node);
            byName.put(name, node);
        }
    }

    @Cuando("el profesor une {string} con {string} mediante la relación {word}")
    public void linkWithType(String origin, String target, String typeValue) {
        RelationType type = RelationType.fromValue(typeValue);
        from = byName.get(origin);
        to = byName.get(target);
        if (type.affectsUnlock()) {
            GraphRule rule = GraphFixtures.rule(PrerequisiteMode.AND);
            rule.getNodeOperands().add(GraphFixtures.requires(to));
            from.setUnlockedBy(rule);
        } else {
            from.relations(type).add(RoadmapFixtures.nodeRelation(to));
        }
        sections.save(unit);
    }

    @Cuando("el profesor pide una relación de tipo {string}")
    public void askForType(String typeValue) {
        try {
            RelationType.fromValue(typeValue);
        } catch (IllegalArgumentException e) {
            rejection = e;
        }
    }

    @Entonces("{string} no exige ningún nodo para desbloquearse")
    public void requiresNoNode(String name) {
        assertTrue(nodes.findRequirementsOf(byName.get(name).getId()).isEmpty());
    }

    @Entonces("{string} exige {string} para desbloquearse")
    public void requiresNode(String requiring, String required) {
        List<String> names = nodes.findRequirementsOf(byName.get(requiring).getId()).stream()
                .map(GraphNode::getName).toList();

        assertEquals(List.of(required), names);
    }

    @Entonces("{string} destraba {string} al completarse")
    public void unlocksWhenCompleted(String required, String unlocked) {
        List<String> names = nodes.findUnlockedBy(byName.get(required).getId()).stream()
                .map(GraphNode::getName).toList();

        assertEquals(List.of(unlocked), names);
    }

    @Entonces("la relación queda guardada en Neo4j como {word}")
    public void storedAs(String typeValue) {
        String relationship = RelationType.fromValue(typeValue).name();

        long stored = neo4j.query("MATCH (:Node {id: $from})-[r:" + relationship + "]->(:Node {id: $to}) RETURN count(r)")
                .bindAll(Map.of("from", from.getId().toString(), "to", to.getId().toString()))
                .fetchAs(Long.class).one().orElseThrow();

        assertEquals(1, stored);
    }

    @Entonces("el tipo se rechaza por estar fuera del catálogo")
    public void typeIsRejected() {
        assertNotNull(rejection, "Un tipo fuera del catálogo debería rechazarse");
        assertTrue(rejection.getMessage().contains("fuera del catálogo"));
    }
}
