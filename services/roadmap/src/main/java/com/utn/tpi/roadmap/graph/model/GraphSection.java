package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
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
 * Sección del roadmap en Neo4j (etiqueta {@code :Section}, T-16.4).
 */
@Node("Section")
@Getter
@Setter
@NoArgsConstructor
public class GraphSection {

    // Mismo id que la fila de section en Postgres: la aplicación genera el
    // UUID y las dos bases lo comparten. Con id asignado, Spring Data Neo4j
    // guarda con MERGE por id: guardar dos veces no duplica la sección.

    /** Id compartido con Postgres. */
    @Id
    private UUID id;

    /** Nombre visible. */
    private String name;

    /** Orden entre las secciones hermanas. */
    private int sortOrder;

    /** Sección de Courses que la originó (HU-36); null si es propia. */
    private UUID courseSectionId;

    /** Bioma visual del mapa (HU-50). */
    private Biome biome;

    /** false = la unidad está oculta en Courses y el alumno no la ve (HU-36). */
    private boolean visible = true;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    private Instant availableUntil;

    /** Posición horizontal en la vista de secciones; null = la ubica el front. */
    private Integer x;

    /** Posición vertical en la vista de secciones; null = la ubica el front. */
    private Integer y;

    /** Alta de la sección. */
    private Instant createdAt;

    /** Baja lógica: distinta de null = dada de baja (DEC-005). */
    private Instant deletedAt;

    /** Nodos de la sección (relación {@code HAS_NODE}). */
    @Relationship(type = "HAS_NODE")
    private List<GraphNode> nodes = new ArrayList<>();

    /** Subsecciones (P6), un solo nivel de anidamiento (decisión D4 de T-16.4). */
    @Relationship(type = "HAS_SUBSECTION")
    private List<GraphSection> subsections = new ArrayList<>();

    /** Regla raíz de desbloqueo de la sección (HU-58); null = sin requisitos. */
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

    /** Lista plana de la unidad, cruda: también exige piezas dadas de baja. */
    private List<UUID> requirementIds = new ArrayList<>();

    /** Aristas planas hacia piezas vigentes, con su id de Postgres. */
    @Relationship(type = "FLAT_PREREQUISITE")
    private List<FlatSectionPrerequisite> flatPrerequisites = new ArrayList<>();

    // Relaciones informativas del catálogo entre secciones (DEC-018), igual que
    // en GraphNode: REQUIRES vive en el árbol de reglas.

    /** Secciones que esta sección recomienda hacer antes; no bloquea. */
    @Relationship(type = "RECOMMENDS")
    private List<SectionRelation> recommends = new ArrayList<>();

    /** Secciones a las que pertenece esta sección. */
    @Relationship(type = "BELONGS_TO")
    private List<SectionRelation> belongsTo = new ArrayList<>();

    /** Secciones relacionadas con esta sección. */
    @Relationship(type = "RELATED_TO")
    private List<SectionRelation> relatedTo = new ArrayList<>();

    /** Secciones de las que esta sección es parte. */
    @Relationship(type = "PART_OF")
    private List<SectionRelation> partOf = new ArrayList<>();

    /**
     * Relaciones informativas de un tipo del catálogo, para leerlas o cargarlas.
     *
     * @param relationType tipo informativo del catálogo
     * @return la lista mutable de relaciones de ese tipo
     * @throws IllegalArgumentException si es REQUIRES, que vive en el árbol de reglas
     */
    public List<SectionRelation> relations(RelationType relationType) {
        return switch (relationType) {
            case RECOMMENDS -> recommends;
            case BELONGS_TO -> belongsTo;
            case RELATED_TO -> relatedTo;
            case PART_OF -> partOf;
            case REQUIRES -> throw new IllegalArgumentException(
                    "REQUIRES no es una relación de la sección: vive en el árbol de reglas (unlockedBy)");
        };
    }
}
