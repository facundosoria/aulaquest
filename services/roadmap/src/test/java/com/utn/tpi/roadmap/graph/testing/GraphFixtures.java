package com.utn.tpi.roadmap.graph.testing;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.GroupOperand;
import com.utn.tpi.roadmap.graph.model.NodeOperand;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.time.Instant;
import java.util.UUID;

/**
 * Datos de prueba del módulo graph (T-16.3): secciones, nodos y reglas con el
 * modelo de docs/T-16-4-MODELO-GRAFO.md, siempre con ids nuevos para que los
 * casos no se pisen entre sí.
 */
public final class GraphFixtures {

    private GraphFixtures() {
    }

    /**
     * Sección vacía con id nuevo.
     * @param name nombre visible
     * @return la sección, sin guardar
     */
    public static GraphSection section(String name) {
        GraphSection section = new GraphSection();
        section.setId(UUID.randomUUID());
        section.setName(name);
        section.setSortOrder(1);
        section.setCreatedAt(Instant.now());
        return section;
    }

    /**
     * Nodo obligatorio con id nuevo y política de vidas estándar.
     * @param type tipo del catálogo
     * @param name nombre visible
     * @param sortOrder orden dentro de la sección
     * @return el nodo, sin guardar
     */
    public static GraphNode node(NodeType type, String name, int sortOrder) {
        GraphNode node = new GraphNode();
        node.setId(UUID.randomUUID());
        node.setType(type);
        node.setName(name);
        node.setSortOrder(sortOrder);
        node.setMandatory(true);
        node.setCreatedAt(Instant.now());
        return node;
    }

    /**
     * Grupo de regla con id nuevo y sin operandos.
     * @param op operador del grupo
     * @return el grupo, sin guardar
     */
    public static GraphRule rule(PrerequisiteMode op) {
        GraphRule rule = new GraphRule();
        rule.setId(UUID.randomUUID());
        rule.setOp(op);
        rule.setCreatedAt(Instant.now());
        return rule;
    }

    /**
     * Operando nodo visible: la arista REQUIRES hacia {@code target}.
     * @param target nodo requerido
     * @return el operando
     */
    public static NodeOperand requires(GraphNode target) {
        NodeOperand operand = new NodeOperand();
        operand.setId(UUID.randomUUID());
        operand.setTarget(target);
        operand.setCreatedAt(Instant.now());
        return operand;
    }

    /**
     * Operando grupo: un AND/OR anidado.
     * @param target grupo anidado
     * @return el operando
     */
    public static GroupOperand group(GraphRule target) {
        GroupOperand operand = new GroupOperand();
        operand.setId(UUID.randomUUID());
        operand.setTarget(target);
        operand.setCreatedAt(Instant.now());
        return operand;
    }

    /**
     * Sección con dos nodos donde el segundo exige al primero (HT-16, escenario 3).
     * @return la sección y sus nodos, sin guardar
     */
    public static TwoNodes twoNodesWithRequires() {
        GraphSection section = section("Unidad 1");
        GraphNode content = node(NodeType.CONTENT, "Variables", 1);
        GraphNode challenge = node(NodeType.THEORETICAL_CHALLENGE, "Quiz de variables", 2);
        GraphRule rule = rule(PrerequisiteMode.AND);
        rule.getNodeOperands().add(requires(content));
        challenge.setUnlockedBy(rule);
        section.getNodes().add(content);
        section.getNodes().add(challenge);
        return new TwoNodes(section, content, challenge, rule.getNodeOperands().get(0));
    }

    /**
     * La unidad de ejemplo de T-16.4: el ejercicio se desbloquea con
     * «Variables y (Quiz de variables o Quiz con IA)» y 200 XP.
     * @return la sección y sus nodos, sin guardar
     */
    public static CombinedRule combinedRule() {
        GraphSection section = section("Unidad 1");
        GraphNode content = node(NodeType.CONTENT, "Variables", 1);
        GraphNode quiz = node(NodeType.THEORETICAL_CHALLENGE, "Quiz de variables", 2);
        GraphNode aiQuiz = node(NodeType.THEORETICAL_CHALLENGE, "Quiz con IA", 3);
        aiQuiz.setLivesPolicy(LivesPolicy.LLM);
        aiQuiz.setMandatory(false);
        GraphNode exercise = node(NodeType.PRACTICAL_CHALLENGE, "Ejercicio integrador", 4);

        GraphRule either = rule(PrerequisiteMode.OR);
        either.getNodeOperands().add(requires(quiz));
        either.getNodeOperands().add(requires(aiQuiz));
        GraphRule root = rule(PrerequisiteMode.AND);
        root.setMinXp(200L);
        root.getNodeOperands().add(requires(content));
        root.getGroupOperands().add(group(either));
        exercise.setUnlockedBy(root);

        section.getNodes().add(content);
        section.getNodes().add(quiz);
        section.getNodes().add(aiQuiz);
        section.getNodes().add(exercise);
        return new CombinedRule(section, content, quiz, aiQuiz, exercise);
    }

    /**
     * Sección con un nodo requerido y el nodo que lo exige.
     * @param section la sección
     * @param required el nodo requerido
     * @param requiring el nodo que lo exige
     * @param operand la arista REQUIRES entre los dos
     */
    public record TwoNodes(GraphSection section, GraphNode required, GraphNode requiring,
                           NodeOperand operand) {
    }

    /**
     * La unidad de ejemplo con la regla combinada.
     * @param section la sección
     * @param content contenido «Variables»
     * @param quiz quiz estándar
     * @param aiQuiz quiz con IA (livesPolicy LLM)
     * @param exercise ejercicio que exige la regla combinada
     */
    public record CombinedRule(GraphSection section, GraphNode content, GraphNode quiz,
                               GraphNode aiQuiz, GraphNode exercise) {
    }
}
