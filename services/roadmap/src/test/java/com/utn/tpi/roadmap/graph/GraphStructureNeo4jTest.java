package com.utn.tpi.roadmap.graph;

import com.utn.tpi.roadmap.graph.config.GraphPersistenceConfig;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.NodeOperand;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures.CombinedRule;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures.TwoNodes;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-16.3 (HT-16, CA3): la estructura del roadmap se guarda y se lee en un Neo4j
 * real con el modelo de docs/T-16-4-MODELO-GRAFO.md. Corre contra el Neo4j de
 * Testcontainers (misma imagen que el compose); sin Docker, se salta.
 */
class GraphStructureNeo4jTest extends Neo4jSpringTest {

    @Autowired
    private GraphSectionRepository sections;

    @Autowired
    private GraphNodeRepository nodes;

    private long count(String cypher, Map<String, Object> parameters) {
        return neo4j.query(cypher).bindAll(parameters).fetchAs(Long.class).one().orElseThrow();
    }

    /** HT-16, escenario 3: una sección con dos nodos unidos por REQUIRES. */
    @Nested
    class SaveAndRead {

        /** Al leer la sección vuelven sus dos nodos con los mismos ids. */
        @Test
        void theSectionComesBackWithItsTwoNodes() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            sections.save(example.section());

            GraphSection read = sections.findById(example.section().getId()).orElseThrow();

            assertAll(
                    () -> assertEquals("Unidad 1", read.getName()),
                    () -> assertEquals(2, read.getNodes().size()),
                    () -> assertTrue(read.getNodes().stream()
                            .anyMatch(n -> n.getId().equals(example.required().getId()))),
                    () -> assertTrue(read.getNodes().stream()
                            .anyMatch(n -> n.getId().equals(example.requiring().getId()))));
        }

        /** El REQUIRES vuelve como operando de la regla, apuntando al nodo requerido. */
        @Test
        void theRequiresComesBackAsARuleOperand() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            sections.save(example.section());

            GraphNode requiring = nodes.findById(example.requiring().getId()).orElseThrow();
            NodeOperand operand = requiring.getUnlockedBy().getNodeOperands().get(0);

            assertAll(
                    () -> assertEquals(PrerequisiteMode.AND, requiring.getUnlockedBy().getOp()),
                    () -> assertEquals(example.operand().getId(), operand.getId()),
                    () -> assertEquals(example.required().getId(), operand.getTarget().getId()),
                    () -> assertTrue(operand.isVisible()),
                    () -> assertNull(operand.getLabel()));
        }

        /** En la base quedan las etiquetas y los tipos de relación del modelo. */
        @Test
        void theGraphUsesTheModelLabelsAndRelationships() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            sections.save(example.section());
            Map<String, Object> ids = Map.of(
                    "section", example.section().getId().toString(),
                    "required", example.required().getId().toString(),
                    "requiring", example.requiring().getId().toString());

            assertEquals(2, count("MATCH (:Section {id: $section})-[:HAS_NODE]->(n:Node) RETURN count(n)", ids));
            assertEquals(1, count("""
                    MATCH (:Node {id: $requiring})-[:UNLOCKED_BY]->(:Rule)-[:HAS_OPERAND]->(:Node {id: $required})
                    RETURN count(*)""", ids));
        }

        /** Los enums se guardan como texto, legibles desde Neo4j Browser. */
        @Test
        void enumsAreStoredAsText() {
            CombinedRule example = GraphFixtures.combinedRule();
            sections.save(example.section());

            Map<String, Object> stored = neo4j.query("MATCH (n:Node {id: $id}) RETURN n.type AS type, n.livesPolicy AS lives")
                    .bind(example.aiQuiz().getId().toString()).to("id")
                    .fetch().one().orElseThrow();

            assertEquals("THEORETICAL_CHALLENGE", stored.get("type"));
            assertEquals("LLM", stored.get("lives"));
        }
    }

    /** Los ids los genera la app y los comparten las dos bases. */
    @Nested
    class SharedIds {

        /** Guardar la misma sección dos veces no duplica secciones, nodos ni reglas. */
        @Test
        void savingTwiceDoesNotDuplicate() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            sections.save(example.section());
            sections.save(example.section());

            assertAll(
                    () -> assertEquals(1, count("MATCH (s:Section) RETURN count(s)", Map.of())),
                    () -> assertEquals(2, count("MATCH (n:Node) RETURN count(n)", Map.of())),
                    () -> assertEquals(1, count("MATCH (r:Rule) RETURN count(r)", Map.of())),
                    () -> assertEquals(1, count("MATCH ()-[o:HAS_OPERAND]->() RETURN count(o)", Map.of())));
        }

        /** Un cambio guardado con el mismo id actualiza el nodo en vez de crear otro. */
        @Test
        void savingWithTheSameIdUpdates() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            sections.save(example.section());

            example.required().setName("Variables y tipos");
            nodes.save(example.required());

            assertEquals("Variables y tipos", nodes.findById(example.required().getId()).orElseThrow().getName());
            assertEquals(2, count("MATCH (n:Node) RETURN count(n)", Map.of()));
        }
    }

    /** Reglas combinadas: «Variables y (Quiz de variables o Quiz con IA)», con 200 XP. */
    @Nested
    class CombinedRules {

        /** El árbol vuelve con el AND, el XP mínimo y el OR anidado. */
        @Test
        void theNestedGroupComesBack() {
            CombinedRule example = GraphFixtures.combinedRule();
            sections.save(example.section());

            GraphRule root = nodes.findById(example.exercise().getId()).orElseThrow().getUnlockedBy();
            GraphRule either = root.getGroupOperands().get(0).getTarget();

            assertAll(
                    () -> assertEquals(PrerequisiteMode.AND, root.getOp()),
                    () -> assertEquals(200L, root.getMinXp()),
                    () -> assertEquals(1, root.getNodeOperands().size()),
                    () -> assertEquals(PrerequisiteMode.OR, either.getOp()),
                    () -> assertEquals(2, either.getNodeOperands().size()));
        }

        /** Lo que exige el ejercicio son las tres hojas del árbol, en orden. */
        @Test
        void theRequirementsAreTheLeavesOfTheTree() {
            CombinedRule example = GraphFixtures.combinedRule();
            sections.save(example.section());

            List<UUID> required = ids(nodes.findRequirementsOf(example.exercise().getId()));

            assertEquals(List.of(example.content().getId(), example.quiz().getId(), example.aiQuiz().getId()),
                    required);
        }

        /** Un quiz del grupo OR destraba el ejercicio aunque esté anidado. */
        @Test
        void aNestedOperandUnlocksTheExercise() {
            CombinedRule example = GraphFixtures.combinedRule();
            sections.save(example.section());

            assertEquals(List.of(example.exercise().getId()), ids(nodes.findUnlockedBy(example.aiQuiz().getId())));
        }

        /** Un nodo sin regla no destraba ni exige nada. */
        @Test
        void aNodeWithoutRuleHasNoRequirements() {
            CombinedRule example = GraphFixtures.combinedRule();
            sections.save(example.section());

            assertTrue(nodes.findRequirementsOf(example.content().getId()).isEmpty());
            assertTrue(nodes.findUnlockedBy(example.exercise().getId()).isEmpty());
        }
    }

    /** Baja lógica (DEC-005): lo dado de baja se conserva pero deja de contar. */
    @Nested
    class SoftDelete {

        /** Un operando dado de baja deja de ser requisito. */
        @Test
        void aDeletedOperandStopsCounting() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            example.operand().setDeletedAt(Instant.now());
            sections.save(example.section());

            assertTrue(nodes.findRequirementsOf(example.requiring().getId()).isEmpty());
            assertEquals(1, count("MATCH ()-[o:HAS_OPERAND]->() RETURN count(o)", Map.of()));
        }

        /** Un nodo dado de baja no aparece como lo que destraba otro. */
        @Test
        void aDeletedNodeIsNotUnlocked() {
            TwoNodes example = GraphFixtures.twoNodesWithRequires();
            example.requiring().setDeletedAt(Instant.now());
            sections.save(example.section());

            assertTrue(nodes.findUnlockedBy(example.required().getId()).isEmpty());
            assertTrue(nodes.findById(example.requiring().getId()).isPresent());
        }
    }

    /** Las escrituras del módulo graph usan el administrador de transacciones de Neo4j. */
    @Nested
    class Transactions {

        @Autowired
        @Qualifier(GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER)
        private PlatformTransactionManager neo4jTransactions;

        /** Lo guardado dentro de una transacción que se revierte no queda en Neo4j. */
        @Test
        void aRolledBackTransactionLeavesNothing() {
            GraphSection section = GraphFixtures.section("Unidad revertida");
            section.getNodes().add(GraphFixtures.node(NodeType.EXAM, "Parcial", 1));

            new TransactionTemplate(neo4jTransactions).executeWithoutResult(status -> {
                sections.save(section);
                status.setRollbackOnly();
            });

            assertFalse(sections.existsById(section.getId()));
            assertEquals(0, count("MATCH (n:Node) RETURN count(n)", Map.of()));
        }

        /** Lo guardado en una transacción confirmada queda con su política de vidas. */
        @Test
        void aCommittedTransactionKeepsTheGraph() {
            GraphSection section = GraphFixtures.section("Unidad confirmada");
            GraphNode recovery = GraphFixtures.node(NodeType.PRACTICAL_CHALLENGE, "Recuperar una vida", 1);
            recovery.setLivesPolicy(LivesPolicy.RECOVERY);
            section.getNodes().add(recovery);

            new TransactionTemplate(neo4jTransactions).executeWithoutResult(status -> sections.save(section));

            assertEquals(LivesPolicy.RECOVERY, nodes.findById(recovery.getId()).orElseThrow().getLivesPolicy());
        }
    }

    private static List<UUID> ids(List<GraphNode> graphNodes) {
        return graphNodes.stream().map(GraphNode::getId).toList();
    }
}
