package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.config.GraphPersistenceConfig;
import com.utn.tpi.roadmap.graph.read.Neo4jStructureLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cuenta lo vigente de un roadmap en Neo4j y calcula su huella canónica
 * (HT-18, T-18.2), con las mismas piezas que copia el proyector: lo dado de
 * baja no cuenta.
 */
@Component
@RequiredArgsConstructor
public class Neo4jGraphCounter {

    /** Unidades vigentes del roadmap. */
    private static final String SECTIONS = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            WHERE section.deletedAt IS NULL
            RETURN DISTINCT section.id""";

    /** Nodos vigentes de unidades vigentes. */
    private static final String NODES = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)-[:HAS_NODE]->(node:Node)
            WHERE section.deletedAt IS NULL AND node.deletedAt IS NULL
            RETURN DISTINCT node.id""";

    /** Unidades y nodos vigentes, como lista, para los conteos siguientes. */
    private static final String PIECES = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            WHERE section.deletedAt IS NULL
            OPTIONAL MATCH (section)-[:HAS_NODE]->(node:Node)
            WHERE node.deletedAt IS NULL
            WITH collect(DISTINCT section) + collect(DISTINCT node) AS pieces
            UNWIND pieces AS piece
            """;

    /** Grupos de reglas de esas piezas, también los anidados. */
    private static final String RULES = PIECES + """
            MATCH (piece)-[:UNLOCKED_BY]->(:Rule)-[:HAS_OPERAND*0..]->(rule:Rule)
            RETURN count(DISTINCT rule)""";

    /** Relaciones informativas que salen de esas piezas. */
    private static final String RELATIONS = PIECES + """
            MATCH (piece)-[relation:RECOMMENDS|BELONGS_TO|RELATED_TO|PART_OF]->()
            RETURN count(DISTINCT relation)""";

    /** Aristas planas que salen de esas piezas (T-18.6). */
    private static final String FLAT_PREREQUISITES = PIECES + """
            MATCH (piece)-[flat:FLAT_PREREQUISITE]->()
            RETURN count(DISTINCT flat)""";

    /** Unidad de cada nodo vigente, para detectar pertenencias viejas. */
    private static final String MEMBERSHIPS = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)-[:HAS_NODE]->(node:Node)
            WHERE section.deletedAt IS NULL AND node.deletedAt IS NULL
            RETURN section.id AS section, node.id AS node""";

    /** Zonas vigentes colgadas de su unidad vigente (HU-58). */
    private static final String SUBSECTIONS = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(parent:Section)-[link:HAS_SUBSECTION]->(zone:Section)
            WHERE parent.deletedAt IS NULL AND zone.deletedAt IS NULL
            RETURN count(DISTINCT link)""";

    /** Si el roadmap está en Neo4j sin baja lógica. */
    private static final String ACTIVE = """
            MATCH (roadmap:Roadmap {id: $id})
            WHERE roadmap.deletedAt IS NULL
            RETURN count(roadmap) > 0""";

    /** Consultas Cypher sueltas. */
    private final Neo4jClient neo4j;

    /** Lectura completa, para la huella semántica. */
    private final Neo4jStructureLoader loader;

    /**
     * Lo que Neo4j tiene vigente del roadmap.
     *
     * @param roadmapId roadmap
     * @return ids y cantidades; todo vacío si el roadmap no está en Neo4j
     */
    @Transactional(transactionManager = GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER, readOnly = true)
    public GraphCounts actual(UUID roadmapId) {
        String id = roadmapId.toString();
        RoadmapDigest digest = loader.load(roadmapId).map(RoadmapDigest::from).orElseGet(RoadmapDigest::empty);
        return new GraphCounts(ids(SECTIONS, id), ids(NODES, id), count(RULES, id), count(RELATIONS, id),
                count(FLAT_PREREQUISITES, id), count(SUBSECTIONS, id), membershipPairs(id), digest);
    }

    /**
     * Si Neo4j todavía tiene vigente el roadmap.
     *
     * @param roadmapId roadmap
     * @return true si está en Neo4j sin baja lógica
     */
    @Transactional(transactionManager = GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER, readOnly = true)
    public boolean isActive(UUID roadmapId) {
        return neo4j.query(ACTIVE).bind(roadmapId.toString()).to("id").fetchAs(Boolean.class).one().orElse(false);
    }

    private Set<GraphCounts.Membership> membershipPairs(String roadmapId) {
        return neo4j.query(MEMBERSHIPS).bind(roadmapId).to("id").fetch().all().stream()
                .map(row -> new GraphCounts.Membership(
                        UUID.fromString(row.get("section").toString()),
                        UUID.fromString(row.get("node").toString())))
                .collect(Collectors.toSet());
    }

    private Set<UUID> ids(String cypher, String roadmapId) {
        return neo4j.query(cypher).bind(roadmapId).to("id").fetchAs(String.class).all().stream()
                .map(UUID::fromString)
                .collect(Collectors.toSet());
    }

    private long count(String cypher, String roadmapId) {
        return neo4j.query(cypher).bind(roadmapId).to("id").fetchAs(Long.class).one().orElse(0L);
    }
}
