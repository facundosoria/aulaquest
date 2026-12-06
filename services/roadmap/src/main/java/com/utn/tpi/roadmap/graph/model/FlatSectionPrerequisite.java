package com.utn.tpi.roadmap.graph.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipId;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Arista plana entre unidades vigentes, tal como está en Postgres (T-18.6):
 * el listado de relaciones la devuelve con su id como un requires.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class FlatSectionPrerequisite {

    /** Id interno de Neo4j; no sale del módulo graph. */
    @RelationshipId
    private String elementId;

    /** Id de la arista en Postgres. */
    private UUID id;

    /** Alta de la arista. */
    private Instant createdAt;

    /** Unidad exigida. */
    @TargetNode
    private GraphSection target;
}
