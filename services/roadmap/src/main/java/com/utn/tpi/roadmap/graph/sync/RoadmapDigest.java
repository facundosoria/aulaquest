package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.GraphEdge;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.GroupOperand;
import com.utn.tpi.roadmap.graph.model.NodeOperand;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.model.SectionOperand;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure.Link;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Huella canónica del roadmap proyectado (HT-18, T-18.2: reconciliación semántica).
 * <p>
 * La reconciliación anterior comparaba ids y cantidades: una relación con otro
 * tipo, una regla con otro operador o un nodo con otra propiedad pasaban
 * inadvertidos. Esta huella serializa de forma estable las propiedades de
 * roadmap, unidades, nodos, reglas y relaciones, y las resume con SHA-256. Vive
 * en memoria: no agrega esquema a Postgres ni a Neo4j.
 */
// Es un serializador cohesivo: la complejidad viene de recorrer cada tipo de
// pieza del mismo modelo, no de responsabilidades mezcladas.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class RoadmapDigest {

    /** Valor visible para un dato nulo. */
    private static final String NULL = "<null>";

    /** Separador interno de la serialización canónica. */
    private static final char SEPARATOR = ';';

    /** Tope de caracteres de un valor en un diff legible. */
    private static final int MAX_DIFF_VALUE = 160;

    /** Nombre de un componente unidad. */
    private static final String UNIT = "unidad";

    /** Nombre de un componente nodo. */
    private static final String NODE = "nodo";

    /** Huella sin componentes: Neo4j no tiene el roadmap. */
    private static final RoadmapDigest EMPTY_DIGEST = new RoadmapDigest(new TreeMap<>());

    /** SHA-256 hexadecimal de la forma canónica. */
    private final String canonicalHash;

    /** Componentes por clave estable. */
    private final SortedMap<String, Component> components;

    private RoadmapDigest(SortedMap<String, Component> source) {
        this.components = Collections.unmodifiableSortedMap(new TreeMap<>(source));
        this.canonicalHash = hashOf(this.components);
    }

    /**
     * Huella vacía, la de un roadmap ausente de Neo4j.
     *
     * @return la huella sin componentes
     */
    public static RoadmapDigest empty() {
        return EMPTY_DIGEST;
    }

    /**
     * Huella de lo que el proyector debería dejar en Neo4j.
     *
     * @param roadmap grafo armado por el mapper desde Postgres
     * @return la huella esperada
     */
    public static RoadmapDigest expected(GraphRoadmap roadmap) {
        Builder builder = new Builder();
        builder.roadmap(roadmap);
        Map<UUID, UUID> parentOf = parentOf(roadmap);
        for (GraphSection section : roadmap.getSections()) {
            builder.section(section, parentOf.get(section.getId()), section.getNodes());
            builder.relations(UNIT, section.getId(), section);
            if (section.getUnlockedBy() != null) {
                builder.rule(UNIT, section.getId(), section.getUnlockedBy());
            }
            for (GraphNode node : section.getNodes()) {
                builder.node(node);
                builder.relations(NODE, node.getId(), node);
                if (node.getUnlockedBy() != null) {
                    builder.rule(NODE, node.getId(), node.getUnlockedBy());
                }
            }
        }
        return builder.build();
    }

    /**
     * Huella de lo que hay hoy en Neo4j, con las mismas piezas que cuenta la
     * reconciliación: sólo lo vigente.
     *
     * @param structure estructura leída de Neo4j
     * @return la huella actual
     */
    public static RoadmapDigest from(Neo4jStructure structure) {
        Builder builder = new Builder();
        builder.roadmap(structure.roadmap().archived(), structure.roadmap().hiddenTypes());
        for (GraphSection section : structure.activeSections()) {
            List<GraphNode> nodes = structure.activeNodesOf(section.getId());
            builder.section(section, structure.parentOf(section.getId()), nodes);
            builder.relations(UNIT, section.getId(), section);
            for (GraphNode node : nodes) {
                builder.node(node);
                builder.relations(NODE, node.getId(), node);
            }
        }
        rulesOf(structure, builder);
        structure.links().forEach(link -> builder.relation(link));
        return builder.build();
    }

    /**
     * Resumen SHA-256 de la huella.
     *
     * @return hexadecimal en minúsculas
     */
    public String hash() {
        return canonicalHash;
    }

    /**
     * Si la huella no tiene ningún componente.
     *
     * @return true si está vacía
     */
    public boolean isEmpty() {
        return components.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof RoadmapDigest digest && canonicalHash.equals(digest.canonicalHash);
    }

    @Override
    public int hashCode() {
        return canonicalHash.hashCode();
    }

    /**
     * Diferencias legibles contra otra huella, nombrando el componente y el
     * campo que cambió.
     *
     * @param actual huella de Neo4j
     * @return una línea por diferencia; vacía si coinciden
     */
    public List<String> differences(RoadmapDigest actual) {
        Objects.requireNonNull(actual, "actual");
        if (isEmpty() || actual.isEmpty()) {
            return emptyDifferences(actual);
        }
        List<String> found = new ArrayList<>();
        SortedSet<String> keys = new TreeSet<>(components.keySet());
        keys.addAll(actual.components.keySet());
        for (String key : keys) {
            compareComponent(found, components.get(key), actual.components.get(key));
        }
        if (found.isEmpty() && !canonicalHash.equals(actual.canonicalHash)) {
            found.add("resumen semántico: los grafos no coinciden");
        }
        return found;
    }

    private List<String> emptyDifferences(RoadmapDigest actual) {
        if (isEmpty() && actual.isEmpty()) {
            return List.of();
        }
        return List.of(isEmpty()
                ? "resumen semántico: sobra el roadmap en Neo4j"
                : "resumen semántico: Neo4j no tiene el roadmap");
    }

    private static void compareComponent(List<String> found, Component expected, Component actual) {
        if (expected == null) {
            found.add("sobra " + labelOf(actual));
            return;
        }
        if (actual == null) {
            found.add("falta " + labelOf(expected));
            return;
        }
        SortedSet<String> fields = new TreeSet<>(expected.fields().keySet());
        fields.addAll(actual.fields().keySet());
        for (String field : fields) {
            String left = expected.fields().get(field);
            String right = actual.fields().get(field);
            if (!Objects.equals(left, right)) {
                found.add(labelOf(expected) + ": campo \"" + field + "\" esperado " + shortValue(left)
                        + " y hay " + shortValue(right));
            }
        }
    }

    private static String labelOf(Component component) {
        return component.id().isEmpty() ? component.label() : component.label() + " " + component.id();
    }

    private static String shortValue(String value) {
        String valueText = value == null ? NULL : value;
        return valueText.length() <= MAX_DIFF_VALUE ? valueText
                : valueText.substring(0, MAX_DIFF_VALUE) + "...";
    }

    private static void rulesOf(Neo4jStructure structure, Builder builder) {
        Set<UUID> sectionIds = structure.activeSectionIds();
        Set<UUID> nodeIds = structure.activeNodeIds();
        structure.rules().forEach((ownerId, rule) -> {
            if (sectionIds.contains(ownerId)) {
                builder.rule(UNIT, ownerId, rule);
            } else if (nodeIds.contains(ownerId)) {
                builder.rule(NODE, ownerId, rule);
            }
        });
    }

    private static Map<UUID, UUID> parentOf(GraphRoadmap roadmap) {
        Map<UUID, UUID> parentOf = new TreeMap<>();
        for (GraphSection section : roadmap.getSections()) {
            for (GraphSection child : section.getSubsections()) {
                parentOf.put(child.getId(), section.getId());
            }
        }
        return parentOf;
    }

    private static String hashOf(SortedMap<String, Component> components) {
        StringBuilder canonical = new StringBuilder();
        components.forEach((key, component) -> {
            append(canonical, key);
            append(canonical, component.label());
            append(canonical, component.id());
            component.fields().forEach((field, value) -> {
                append(canonical, field);
                append(canonical, value);
            });
        });
        return sha256(canonical.toString());
    }

    private static void append(StringBuilder canonical, String value) {
        if (value == null) {
            canonical.append('-');
        } else {
            canonical.append(value.length()).append(':').append(value);
        }
        canonical.append(SEPARATOR);
    }

    private static String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 no disponible", failure);
        }
    }

    private static String text(Object value) {
        if (value == null) {
            return NULL;
        }
        return value instanceof Enum<?> enumeration ? enumeration.name() : value.toString();
    }

    private static String instant(Instant value) {
        return value == null ? NULL : value.toString();
    }

    private static String listOfNodes(List<GraphNode> nodes) {
        return nodes.stream()
                .sorted(Comparator.comparingInt(GraphNode::getSortOrder).thenComparing(GraphNode::getId))
                .map(node -> text(node.getId()))
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static String hiddenTypes(List<RelationType> types) {
        return types.stream().map(RoadmapDigest::text).sorted().collect(Collectors.joining(", ", "[", "]"));
    }

    private static String operandsOf(GraphRule rule) {
        SortedMap<Integer, String> operands = new TreeMap<>();
        rule.getNodeOperands().forEach(operand -> operands.put(operand.getPosition(), leaf(operand)));
        rule.getSectionOperands().forEach(operand -> operands.put(operand.getPosition(), leaf(operand)));
        rule.getGroupOperands().forEach(operand -> operands.put(operand.getPosition(), group(operand)));
        return String.join(" & ", operands.values());
    }

    private static String operandsOf(RuleGroup rule) {
        return rule.operands().stream().map(RoadmapDigest::operandOf).collect(Collectors.joining(" & "));
    }

    private static String operandOf(RuleNode operand) {
        if (operand instanceof RuleGroup child) {
            return "G[" + text(child.op()) + ", " + text(child.minXp()) + "]" + operandsOf(child);
        }
        RuleLeaf leaf = (RuleLeaf) operand;
        return "L[" + text(leaf.elementType()) + ", " + text(leaf.elementId()) + "]";
    }

    private static String leaf(NodeOperand operand) {
        return "L[" + text(operand.getElementType()) + ", " + text(operand.getTarget().getId()) + "]";
    }

    private static String leaf(SectionOperand operand) {
        return "L[" + text(operand.getElementType()) + ", " + text(operand.getTarget().getId()) + "]";
    }

    private static String group(GroupOperand operand) {
        GraphRule target = operand.getTarget();
        return "G[" + text(target.getOp()) + ", " + text(target.getMinXp()) + "]" + operandsOf(target);
    }

    /**
     * Un componente canónico: qué es, su id y sus campos.
     *
     * @param label nombre legible del tipo de componente
     * @param id id del componente, o cadena vacía para el roadmap
     * @param fields valores canónicos por nombre de campo
     */
    private record Component(String label, String id, SortedMap<String, String> fields) {

        // Copia inmutable y ordenada de los campos.
        Component {
            fields = Collections.unmodifiableSortedMap(new TreeMap<>(fields));
        }
    }

    /**
     * Acumula componentes durante el recorrido del grafo.
     */
    private static final class Builder {

        /** Componentes acumulados por clave estable. */
        private final SortedMap<String, Component> components = new TreeMap<>();

        /**
         * Huella construida.
         *
         * @return la huella con los componentes acumulados
         */
        RoadmapDigest build() {
            return new RoadmapDigest(components);
        }

        /**
         * Roadmap esperado.
         *
         * @param roadmap grafo del mapper
         */
        void roadmap(GraphRoadmap roadmap) {
            roadmap(roadmap.isArchived(), roadmap.getHiddenRelationTypes());
        }

        /**
         * Roadmap con sus flags.
         *
         * @param archived si el curso está archivado
         * @param hidden tipos de relación ocultos
         */
        void roadmap(boolean archived, List<RelationType> hidden) {
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("archived", text(archived));
            fields.put("hiddenRelationTypes", hiddenTypes(hidden));
            add("roadmap", "roadmap", "", fields);
        }

        /**
         * Unidad con su ventana y los nodos que contiene.
         *
         * @param section unidad
         * @param parentId zona contenedora, o null
         * @param nodes nodos de la unidad
         */
        void section(GraphSection section, UUID parentId, List<GraphNode> nodes) {
            String id = text(section.getId());
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("name", text(section.getName()));
            fields.put("storedRuleJson", text(section.getStoredRuleJson()));
            fields.put("gateRulesVersion", text(section.getGateRulesVersion()));
            fields.put("sortOrder", text(section.getSortOrder()));
            fields.put("visible", text(section.isVisible()));
            fields.put("biome", text(section.getBiome()));
            fields.put("courseSectionId", text(section.getCourseSectionId()));
            fields.put("parentSectionId", text(parentId));
            fields.put("availableFrom", instant(section.getAvailableFrom()));
            fields.put("availableUntil", instant(section.getAvailableUntil()));
            fields.put("nodes", listOfNodes(nodes));
            add("section:" + id, "unidad", id, fields);
        }

        /**
         * Nodo con todas sus propiedades proyectadas.
         *
         * @param node nodo
         */
        void node(GraphNode node) {
            String id = text(node.getId());
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("type", text(node.getType()));
            fields.put("storedRuleJson", text(node.getStoredRuleJson()));
            fields.put("gateRulesVersion", text(node.getGateRulesVersion()));
            fields.put("name", text(node.getName()));
            fields.put("description", text(node.getDescription()));
            fields.put("iconKey", text(node.getIconKey()));
            fields.put("sortOrder", text(node.getSortOrder()));
            fields.put("mandatory", text(node.isMandatory()));
            fields.put("livesPolicy", text(node.getLivesPolicy()));
            fields.put("available", text(node.isAvailable()));
            fields.put("availableFrom", instant(node.getAvailableFrom()));
            fields.put("availableUntil", instant(node.getAvailableUntil()));
            fields.put("allowedRetries", text(node.getAllowedRetries()));
            fields.put("timeLimitMinutes", text(node.getTimeLimitMinutes()));
            fields.put("challengeUnavailable", text(node.isChallengeUnavailable()));
            fields.put("challengePublished", text(node.isChallengePublished()));
            fields.put("challengeId", text(node.getChallengeId()));
            fields.put("contentId", text(node.getContentId()));
            fields.put("difficulty", text(node.getDifficulty()));
            fields.put("resourceUrl", text(node.getResourceUrl()));
            fields.put("resourceType", text(node.getResourceType()));
            fields.put("biome", text(node.getBiome()));
            fields.put("x", text(node.getX()));
            fields.put("y", text(node.getY()));
            fields.put("usesAi", text(node.getUsesAi()));
            fields.put("aiMode", text(node.getAiMode()));
            fields.put("agentLevel", text(node.getAgentLevel()));
            fields.put("aiRoles", text(node.getAiRoles()));
            fields.put("allowedItemEffects", text(node.getAllowedItemEffects()));
            add("node:" + id, "nodo", id, fields);
        }

        /**
         * Regla esperada de una unidad o un nodo.
         *
         * @param ownerKind {@code unidad} o {@code nodo}
         * @param ownerId dueño de la regla
         * @param rule regla del mapper
         */
        void rule(String ownerKind, UUID ownerId, GraphRule rule) {
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("op", text(rule.getOp()));
            fields.put("min_xp", text(rule.getMinXp()));
            fields.put("operands", operandsOf(rule));
            add("rule:" + ownerKind + ":" + text(ownerId), "regla de " + ownerKind, text(ownerId), fields);
        }

        /**
         * Regla leída de Neo4j.
         *
         * @param ownerKind {@code unidad} o {@code nodo}
         * @param ownerId dueño de la regla
         * @param rule regla leída
         */
        void rule(String ownerKind, UUID ownerId, RuleGroup rule) {
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("op", text(rule.op()));
            fields.put("min_xp", text(rule.minXp()));
            fields.put("operands", operandsOf(rule));
            add("rule:" + ownerKind + ":" + text(ownerId), "regla de " + ownerKind, text(ownerId), fields);
        }

        /**
         * Relaciones informativas de una unidad o un nodo esperados.
         *
         * @param ownerKind {@code unidad} o {@code nodo}
         * @param ownerId dueño de las relaciones
         * @param owner pieza con las listas por tipo
         */
        void relations(String ownerKind, UUID ownerId, GraphSection owner) {
            RelationType.informative().forEach(type -> owner.relations(type)
                    .forEach(edge -> relation(ownerKind, ownerId, edge, type, edge.getTarget().getId())));
        }

        /**
         * Relaciones informativas de un nodo esperadas.
         *
         * @param ownerKind {@code unidad} o {@code nodo}
         * @param ownerId dueño de las relaciones
         * @param owner nodo con las listas por tipo
         */
        void relations(String ownerKind, UUID ownerId, GraphNode owner) {
            RelationType.informative().forEach(type -> owner.relations(type)
                    .forEach(edge -> relation(ownerKind, ownerId, edge, type, edge.getTarget().getId())));
        }

        /**
         * Relación informativa leída de Neo4j.
         *
         * @param link arista leída; las planas se omiten
         */
        void relation(Link link) {
            if (link.type() == RelationType.REQUIRES) {
                return;
            }
            String ownerKind = link.element() == RelationElement.NODE ? NODE : UNIT;
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("type", text(link.type()));
            fields.put("source", text(link.sourceId()));
            fields.put("target", text(link.targetId()));
            fields.put("label", text(link.label()));
            fields.put("visible", text(link.visible()));
            String id = text(link.id());
            add("relation:" + ownerKind + ":" + id, "relación de " + ownerKind, id, fields);
        }

        private void relation(String ownerKind, UUID ownerId, GraphEdge edge, RelationType type, UUID targetId) {
            SortedMap<String, String> fields = new TreeMap<>();
            fields.put("type", text(type));
            fields.put("source", text(ownerId));
            fields.put("target", text(targetId));
            fields.put("label", text(edge.getLabel()));
            fields.put("visible", text(edge.isVisible()));
            String id = text(edge.getId());
            add("relation:" + ownerKind + ":" + id, "relación de " + ownerKind, id, fields);
        }

        private void add(String key, String label, String id, SortedMap<String, String> fields) {
            components.put(key, new Component(label, id, fields));
        }
    }
}
