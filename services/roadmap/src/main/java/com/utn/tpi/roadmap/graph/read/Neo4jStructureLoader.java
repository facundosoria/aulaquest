package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.config.GraphPersistenceConfig;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure.Link;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure.RoadmapData;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lee un roadmap entero de Neo4j en pocas consultas (HT-18, T-18.6): las
 * piezas con sus propiedades, las reglas como árbol y las aristas.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class Neo4jStructureLoader {

    // Todo va en una transacción de lectura: las consultas ven la misma copia
    // aunque el proyector esté escribiendo otra al mismo tiempo.

    /** Datos propios del roadmap. */
    private static final String ROADMAP = """
            MATCH (roadmap:Roadmap {id: $id})
            RETURN roadmap.courseCohortId AS cohort, roadmap.archived AS archived,
                   roadmap.hiddenRelationTypes AS hidden""";

    /**
     * Propiedades escalares de las unidades: devolver el nodo haría que Spring
     * Data hidrate todas sus relaciones aunque la lectura las arme con Cypher.
     */
    static final String SECTION_PROPERTIES = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            RETURN properties(section) AS props
            ORDER BY section.sortOrder, section.id""";

    /** Propiedades escalares de los nodos, sin hidratar relaciones. */
    static final String NODE_PROPERTIES = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(:Section)-[:HAS_NODE]->(node:Node)
            WITH DISTINCT node
            RETURN properties(node) AS props
            ORDER BY node.sortOrder, node.id""";

    /** Qué nodo cuelga de qué unidad. */
    private static final String MEMBERSHIP = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)-[:HAS_NODE]->(node:Node)
            RETURN section.id AS section, node.id AS node""";

    /** Qué zona cuelga de qué unidad (T-58.2). */
    private static final String PARENTS = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(parent:Section)-[:HAS_SUBSECTION]->(zone:Section)
            RETURN parent.id AS parent, zone.id AS zone""";

    /** Unidades y nodos vigentes del roadmap, como lista. */
    private static final String ACTIVE_PIECES = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            WHERE section.deletedAt IS NULL
            OPTIONAL MATCH (section)-[:HAS_NODE]->(node:Node)
            WHERE node.deletedAt IS NULL
            WITH collect(DISTINCT section) + collect(DISTINCT node) AS pieces
            UNWIND pieces AS owner
            """;

    /** Grupos de la regla de cada dueño vigente, también los anidados. */
    private static final String GROUPS = ACTIVE_PIECES + """
            MATCH (owner)-[:UNLOCKED_BY]->(root:Rule)-[:HAS_OPERAND*0..]->(rule:Rule)
            RETURN DISTINCT owner.id AS owner, root.id AS root, rule.id AS id, rule.op AS op,
                   rule.minXp AS minXp""";

    /** Operandos de esos grupos, con su lugar. */
    private static final String OPERANDS = """
            MATCH (rule:Rule)-[operand:HAS_OPERAND]->(target)
            WHERE rule.id IN $groups
            RETURN rule.id AS rule, operand.position AS position, target.id AS target,
                   operand.elementType AS elementType, 'Rule' IN labels(target) AS nested""";

    /** Aristas planas e informativas que salen de las piezas vigentes. */
    static final String LINKS = ACTIVE_PIECES + """
            MATCH (owner)-[link:FLAT_PREREQUISITE|RECOMMENDS|BELONGS_TO|RELATED_TO|PART_OF]->(target)
            WHERE target.deletedAt IS NULL
            RETURN link.id AS id, owner.id AS source, target.id AS target, type(link) AS type,
                   properties(link)['label'] AS label, coalesce(link.visible, true) AS visible,
                   'Node' IN labels(owner) AS nodes
            ORDER BY link.createdAt, link.id""";

    // label es opcional: Spring Data omite la propiedad cuando es nula y, si
    // ninguna arista la tuvo nunca, Neo4j avisa 01N52 por nombrarla en forma
    // estática. properties(link)['label'] devuelve lo mismo sin ese aviso.

    /** Tipo de la arista plana en Neo4j. */
    private static final String FLAT = "FLAT_PREREQUISITE";

    /** Parámetro del roadmap. */
    private static final String ID = "id";

    /** Cypher suelto. */
    private final Neo4jClient neo4j;

    /**
     * El roadmap tal como está en Neo4j.
     *
     * @param roadmapId roadmap
     * @return la estructura, o vacía si el roadmap no está en Neo4j
     */
    @Transactional(transactionManager = GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER, readOnly = true)
    public Optional<Neo4jStructure> load(UUID roadmapId) {
        String id = roadmapId.toString();
        return neo4j.query(ROADMAP).bind(id).to(ID).fetch().one()
                .map(row -> new RoadmapData(roadmapId, uuid(row.get("cohort")),
                        Boolean.TRUE.equals(row.get("archived")), hiddenTypes(row.get("hidden"))))
                .map(roadmap -> new Neo4jStructure(roadmap, sectionsOf(id),
                        nodesBySection(id), rulesOf(id), linksOf(id), parentsOf(id)));
    }

    private List<GraphSection> sectionsOf(String id) {
        return neo4j.query(SECTION_PROPERTIES).bind(id).to(ID).fetch().all().stream()
                .map(row -> Neo4jScalarMapper.section(propertiesOf(row)))
                .toList();
    }

    private Map<UUID, UUID> parentsOf(String id) {
        return neo4j.query(PARENTS).bind(id).to(ID).fetch().all().stream()
                .collect(Collectors.toMap(row -> uuid(row.get("zone")), row -> uuid(row.get("parent")),
                        (first, second) -> first));
    }

    private Map<UUID, List<GraphNode>> nodesBySection(String id) {
        Map<UUID, UUID> sectionOfNode = neo4j.query(MEMBERSHIP).bind(id).to(ID).fetch().all().stream()
                .collect(Collectors.toMap(row -> uuid(row.get("node")), row -> uuid(row.get("section")),
                        (first, second) -> first));
        List<GraphNode> allNodes = neo4j.query(NODE_PROPERTIES).bind(id).to(ID).fetch().all().stream()
                .map(row -> Neo4jScalarMapper.node(propertiesOf(row)))
                .toList();
        return groupBySection(allNodes, sectionOfNode);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> propertiesOf(Map<String, Object> row) {
        return (Map<String, Object>) row.get("props");
    }

    /**
     * Agrupa por unidad y omite los nodos sin {@code HAS_NODE}: no se pueden
     * ubicar y forzarían un fallback a Postgres en cada pedido.
     *
     * @param nodes nodos leídos de Neo4j
     * @param sectionOfNode unidad de cada nodo
     * @return nodos agrupados por unidad
     */
    static Map<UUID, List<GraphNode>> groupBySection(List<GraphNode> nodes, Map<UUID, UUID> sectionOfNode) {
        List<GraphNode> assigned = nodes.stream()
                .filter(node -> sectionOfNode.containsKey(node.getId()))
                .toList();
        int orphans = nodes.size() - assigned.size();
        if (orphans > 0) {
            log.warn("Se omiten {} nodos sin unidad en la copia de Neo4j", orphans);
        }
        return assigned.stream()
                .collect(Collectors.groupingBy(node -> sectionOfNode.get(node.getId()), LinkedHashMap::new,
                        Collectors.toList()));
    }

    private Map<UUID, RuleGroup> rulesOf(String id) {
        Collection<Map<String, Object>> groupRows = neo4j.query(GROUPS).bind(id).to(ID).fetch().all();
        if (groupRows.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Group> groups = new HashMap<>();
        Map<UUID, UUID> rootOfOwner = new HashMap<>();
        groupRows.forEach(row -> {
            groups.putIfAbsent(uuid(row.get("id")), Group.of(row.get("op"), row.get("minXp")));
            rootOfOwner.put(uuid(row.get("owner")), uuid(row.get("root")));
        });
        List<String> groupIds = groups.keySet().stream().map(UUID::toString).toList();
        neo4j.query(OPERANDS).bind(groupIds).to("groups").fetch().all()
                .forEach(row -> groups.get(uuid(row.get("rule"))).operands().add(Operand.of(row)));
        return rootOfOwner.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> treeOf(entry.getValue(), groups)));
    }

    // Neo4j no guarda el orden de las relaciones: cada operando lleva su lugar
    // en el grupo (T-18.6) y se vuelve a ordenar acá.
    private static RuleGroup treeOf(UUID groupId, Map<UUID, Group> groups) {
        Group group = groups.get(groupId);
        List<RuleNode> operands = group.operands().stream()
                .sorted(Comparator.comparingLong(Operand::position))
                .<RuleNode>map(operand -> operand.nested() ? treeOf(operand.target(), groups)
                        : new RuleLeaf(operand.target(), operand.elementType()))
                .toList();
        return new RuleGroup(group.op(), group.minXp(), operands);
    }

    /**
     * Tipo explícito de una hoja tal como quedó guardado en la arista. Las
     * reglas heredadas no lo guardan y siguen leyéndose con tipo nulo.
     *
     * @param stored valor guardado en {@code HAS_OPERAND.elementType}
     * @return el tipo, o null si la regla es heredada
     */
    static RuleElementType elementTypeOf(Object stored) {
        return stored == null ? null : RuleElementType.valueOf(stored.toString());
    }

    private List<Link> linksOf(String id) {
        return neo4j.query(LINKS).bind(id).to(ID).fetch().all().stream()
                .map(row -> new Link(uuid(row.get(ID)),
                        Boolean.TRUE.equals(row.get("nodes")) ? RelationElement.NODE : RelationElement.SECTION,
                        uuid(row.get("source")), uuid(row.get("target")), typeOf((String) row.get("type")),
                        (String) row.get("label"), Boolean.TRUE.equals(row.get("visible"))))
                .toList();
    }

    private static RelationType typeOf(String stored) {
        return FLAT.equals(stored) ? RelationType.REQUIRES : RelationType.valueOf(stored);
    }

    private static List<RelationType> hiddenTypes(Object stored) {
        if (!(stored instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().map(value -> RelationType.valueOf(value.toString())).sorted().toList();
    }

    private static UUID uuid(Object stored) {
        return stored == null ? null : UUID.fromString(stored.toString());
    }

    /**
     * Un grupo mientras se arma el árbol.
     *
     * @param op operador
     * @param minXp XP mínimo, o null
     * @param operands operandos sin ordenar
     */
    private record Group(PrerequisiteMode op, Long minXp, List<Operand> operands) {

        static Group of(Object op, Object minXp) {
            return new Group(op == null ? PrerequisiteMode.AND : PrerequisiteMode.valueOf(op.toString()),
                    minXp == null ? null : ((Number) minXp).longValue(), new ArrayList<>());
        }
    }

    /**
     * Un operando de un grupo.
     *
     * @param position lugar en el grupo
     * @param target pieza o grupo al que apunta
     * @param elementType tipo explícito de la hoja; null si es heredada
     * @param nested si es un grupo anidado
     */
    private record Operand(long position, UUID target, RuleElementType elementType, boolean nested) {

        static Operand of(Map<String, Object> row) {
            Object position = row.get("position");
            return new Operand(position == null ? 0 : ((Number) position).longValue(), uuid(row.get("target")),
                    elementTypeOf(row.get("elementType")), Boolean.TRUE.equals(row.get("nested")));
        }
    }
}
