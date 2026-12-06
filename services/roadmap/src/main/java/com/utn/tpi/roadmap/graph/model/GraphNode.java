package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ResourceType;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Nodo del recorrido en Neo4j (etiqueta {@code :Node}, T-16.4).
 */
@Node("Node")
@Getter
@Setter
@NoArgsConstructor
public class GraphNode {

    // Las propiedades son las de la tabla node, sin campos libres (DEC-018).
    // Los desafíos de IA y de recuperación de vida se distinguen por
    // livesPolicy (LLM, RECOVERY), no por el tipo (decisión D2 de T-16.4).

    /** Id compartido con Postgres. */
    @Id
    private UUID id;

    /** Tipo del catálogo cerrado. */
    private NodeType type;

    /** Nombre visible. */
    private String name;

    /** Descripción visible. */
    private String description;

    /** Ícono elegido por el profesor (HU-43). */
    private IconKey iconKey;

    /** Orden dentro de la sección. */
    private int sortOrder;

    /** Lectura o desafío obligatorio. */
    private boolean mandatory;

    /** Cómo trata las vidas al iniciar el desafío (T-15.4). */
    private LivesPolicy livesPolicy = LivesPolicy.STANDARD;

    /** Disponible para el alumno. */
    private boolean available = true;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    private Instant availableUntil;

    /** Intentos permitidos; null = sin límite configurado. */
    private Integer allowedRetries;

    /** Tiempo límite en minutos; null = sin límite configurado. */
    private Integer timeLimitMinutes;

    /** Efectos de ítem permitidos, separados por coma; null = sin override. */
    private String allowedItemEffects;

    /** El nodo se apoya en IA; null = sin override (hereda del desafío). */
    private Boolean usesAi;

    /** How the AI helps; null when the node does not choose. */
    private AiMode aiMode;

    /** Agent level; null unless the mode is AGENT. */
    private AgentLevel agentLevel;

    /** Asistentes del nodo separados por coma; null = sin override. */
    private String aiRoles;

    /** El Motor dio de baja el desafío del nodo (T-32.1, HU-01 CA8). */
    private boolean challengeUnavailable;

    /** El desafío del nodo está publicado en el Motor (true si no tiene desafío). */
    private boolean challengePublished = true;

    /** Desafío del pool del Motor (HU-47). */
    private UUID challengeId;

    /** Material de Courses (HU-04). */
    private UUID contentId;

    /** Clave de dificultad de PAR-01. */
    private String difficulty;

    /** Enlace del recurso de lectura. */
    private String resourceUrl;

    /** Formato del recurso de lectura. */
    private ResourceType resourceType;

    /** Bioma propio del nodo. */
    private String biome;

    /** Posición horizontal en la vista de grafo; null = la ubica el front. */
    private Integer x;

    /** Posición vertical en la vista de grafo; null = la ubica el front. */
    private Integer y;

    /** Alta del nodo. */
    private Instant createdAt;

    /** Baja lógica: distinta de null = dado de baja (DEC-005). */
    private Instant deletedAt;

    /** Regla raíz de desbloqueo; null = sin prerrequisitos. */
    @Relationship(type = "UNLOCKED_BY")
    private GraphRule unlockedBy;

    // La regla de arriba es la que evalúa el gate, ya armada. Lo de abajo es
    // la forma plana de Postgres: el editor la lee tal cual cuando la
    // estructura se lee de Neo4j (T-18.6). B4 usa los datos crudos
    // para el gate, además de las aristas compiladas que usa el editor.

    /** Modo AND u OR de la lista plana, aunque haya un árbol guardado. */
    private PrerequisiteMode prerequisiteMode = PrerequisiteMode.AND;

    /** Si la regla salió de un árbol guardado y no de la lista plana. */
    private boolean storedRule;

    /** Original stored tree, including inactive leaves (B4). */
    private String storedRuleJson;

    /** Gate format version; zero means the projection predates B4. */
    private int gateRulesVersion;

    /** Lista plana del nodo, cruda: también exige piezas dadas de baja. */
    private List<UUID> requirementIds = new ArrayList<>();

    /** Aristas planas hacia piezas vigentes, con su id de Postgres. */
    @Relationship(type = "FLAT_PREREQUISITE")
    private List<FlatNodePrerequisite> flatPrerequisites = new ArrayList<>();

    // Relaciones informativas del catálogo (DEC-018). Solo REQUIRES bloquea, y
    // no aparece acá: vive en el árbol de reglas (decisión D1 de T-16.4).

    /** Nodos que este nodo recomienda hacer antes; no bloquea. */
    @Relationship(type = "RECOMMENDS")
    private List<NodeRelation> recommends = new ArrayList<>();

    /** Nodos a los que pertenece este nodo. */
    @Relationship(type = "BELONGS_TO")
    private List<NodeRelation> belongsTo = new ArrayList<>();

    /** Nodos relacionados con este nodo. */
    @Relationship(type = "RELATED_TO")
    private List<NodeRelation> relatedTo = new ArrayList<>();

    /** Nodos de los que este nodo es parte. */
    @Relationship(type = "PART_OF")
    private List<NodeRelation> partOf = new ArrayList<>();

    /**
     * Relaciones informativas de un tipo del catálogo, para leerlas o cargarlas.
     *
     * @param relationType tipo informativo del catálogo
     * @return la lista mutable de relaciones de ese tipo
     * @throws IllegalArgumentException si es REQUIRES, que vive en el árbol de reglas
     */
    public List<NodeRelation> relations(RelationType relationType) {
        return switch (relationType) {
            case RECOMMENDS -> recommends;
            case BELONGS_TO -> belongsTo;
            case RELATED_TO -> relatedTo;
            case PART_OF -> partOf;
            case REQUIRES -> throw new IllegalArgumentException(
                    "REQUIRES no es una relación del nodo: vive en el árbol de reglas (unlockedBy)");
        };
    }
}
