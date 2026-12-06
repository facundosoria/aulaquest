package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.config.GraphPersistenceConfig;
import com.utn.tpi.roadmap.graph.repositories.GraphRoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Copia un roadmap entero de Postgres a Neo4j (T-18.3, DEC-021). Es
 * idempotente: copiar dos veces deja el mismo grafo.
 */
@Service
@RequiredArgsConstructor
public class RoadmapProjector {

    // Todo pasa en una transacción de Neo4j: el guardado del roadmap, la baja
    // lógica de lo que se dio de baja en Postgres y la limpieza de reglas
    // viejas. Si algo falla no queda un grafo a medias y la marca sigue
    // pendiente para el próximo intento.

    /** Baja lógica de unidades y nodos que en Postgres ya no están vigentes. */
    private static final String SOFT_DELETE_CYPHER = """
            MATCH (piece) WHERE (piece:Section OR piece:Node) AND piece.id IN $ids AND piece.deletedAt IS NULL
            SET piece.deletedAt = $now""";

    /** Baja lógica del roadmap que en Postgres ya no está vigente. */
    private static final String SOFT_DELETE_ROADMAP_CYPHER = """
            MATCH (roadmap:Roadmap {id: $id}) WHERE roadmap.deletedAt IS NULL SET roadmap.deletedAt = $now""";

    // Las reglas, las relaciones con tipo y la contención de las zonas son
    // derivadas: se borran y se vuelven a crear en cada copia. Spring Data
    // Neo4j no reconoce como propias las aristas guardadas en una copia
    // anterior (no conserva su id interno) y, sin esto, las duplicaría. Una
    // zona hoy no cambia de unidad, pero si cambiara, su arista vieja no
    // quedaría colgada. Unidades y nodos se actualizan por su id.
    /** Relaciones con tipo, aristas planas y zonas de las unidades y nodos del roadmap. */
    private static final String CLEAR_RELATIONS_CYPHER = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            OPTIONAL MATCH (section)-[:HAS_NODE]->(node:Node)
            WITH collect(DISTINCT section) + collect(DISTINCT node) AS pieces
            UNWIND pieces AS piece
            MATCH (piece)-[relation:RECOMMENDS|BELONGS_TO|RELATED_TO|PART_OF|FLAT_PREREQUISITE|HAS_SUBSECTION]->()
            DELETE relation""";

    // Un nodo sí puede cambiar de unidad: sin borrar su HAS_NODE viejo, el
    // lector lo pondría en las dos unidades. Se limpia sólo la pertenencia de
    // los nodos vigentes que se van a volver a guardar; así los nodos dados de
    // baja conservan su lugar en el grafo con su deletedAt.
    /** Pertenencia vieja de los nodos vigentes; el guardado la vuelve a crear. */
    private static final String CLEAR_MEMBERSHIP_CYPHER = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(:Section)-[link:HAS_NODE]->(node:Node)
            WHERE node.id IN $nodes
            DELETE link""";

    /** Grupos de regla (con sus operandos) de las unidades y nodos del roadmap. */
    private static final String CLEAR_RULES_CYPHER = """
            MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->(section:Section)
            OPTIONAL MATCH (section)-[:HAS_NODE]->(node:Node)
            WITH collect(DISTINCT section) + collect(DISTINCT node) AS pieces
            UNWIND pieces AS piece
            MATCH (piece)-[:UNLOCKED_BY]->(:Rule)-[:HAS_OPERAND*0..]->(rule:Rule)
            DETACH DELETE rule""";

    // Red de seguridad: un grupo que quedó sin quien lo apunte (por ejemplo de
    // una pieza que se movió de roadmap) no le sirve a nadie y se borra.
    // Recorre toda la base porque un grupo huérfano ya no dice de qué roadmap
    // era. Igual no pisa a otro escritor: un grupo nuevo se crea colgado de su
    // pieza en la misma transacción, y otra copia lo ve recién en el commit,
    // con la arista que lo apunta.
    /** Grupos de regla que ya no cuelgan de ningún nodo, unidad ni grupo. */
    private static final String ORPHAN_RULES_CYPHER = """
            MATCH (rule:Rule) WHERE NOT ()-[:UNLOCKED_BY]->(rule) AND NOT ()-[:HAS_OPERAND]->(rule)
            DETACH DELETE rule""";

    /** Foto de Postgres del roadmap. */
    private final RoadmapStructureReader reader;

    /** Foto de Postgres convertida al modelo de Neo4j. */
    private final RoadmapGraphMapper mapper;

    /** Roadmaps en Neo4j. */
    private final GraphRoadmapRepository graphRoadmaps;

    /** Consultas Cypher sueltas. */
    private final Neo4jClient neo4j;

    /**
     * Copia el roadmap a Neo4j tal como está ahora en Postgres.
     *
     * @param roadmapId roadmap a copiar
     * @return true si lo copió; false si no está vigente en Postgres
     */
    @Transactional(transactionManager = GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER)
    public boolean project(UUID roadmapId) {
        Optional<RoadmapSnapshot> snapshot = reader.read(roadmapId);
        // Las propiedades deletedAt del modelo son Instant: se bindea un
        // temporal que el driver y Spring Data Neo4j mapean de vuelta, no un
        // String que rompería la lectura del grafo después de una baja.
        OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC);
        if (snapshot.isEmpty()) {
            neo4j.query(SOFT_DELETE_ROADMAP_CYPHER).bind(roadmapId.toString()).to("id").bind(now).to("now").run();
            return false;
        }
        // Las reglas se limpian antes de tocar la pertenencia: CLEAR_RULES
        // llega a los nodos por HAS_NODE.
        neo4j.query(CLEAR_RULES_CYPHER).bind(roadmapId.toString()).to("id").run();
        neo4j.query(CLEAR_RELATIONS_CYPHER).bind(roadmapId.toString()).to("id").run();
        List<String> activeNodes = snapshot.get().sections().stream()
                .flatMap(section -> section.nodes().stream())
                .map(node -> node.node().getId().toString())
                .toList();
        if (!activeNodes.isEmpty()) {
            neo4j.query(CLEAR_MEMBERSHIP_CYPHER).bind(roadmapId.toString()).to("id")
                    .bind(activeNodes).to("nodes").run();
        }
        // Un nodo que desapareció sólo de Neo4j deja su grupo huérfano con sus
        // aristas, y el guardado chocaría con sus mismos ids derivados (T-18.2).
        neo4j.query(ORPHAN_RULES_CYPHER).run();
        graphRoadmaps.save(mapper.map(snapshot.get()));
        List<String> deleted = snapshot.get().deletedIds().stream().map(UUID::toString).toList();
        if (!deleted.isEmpty()) {
            neo4j.query(SOFT_DELETE_CYPHER).bind(deleted).to("ids").bind(now).to("now").run();
        }
        neo4j.query(ORPHAN_RULES_CYPHER).run();
        return true;
    }
}
