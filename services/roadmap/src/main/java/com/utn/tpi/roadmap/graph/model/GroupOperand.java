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
 * Operando grupo de una regla: un AND/OR anidado dentro de otro.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class GroupOperand {

    /** Id interno de Neo4j; no sale del módulo graph. */
    @RelationshipId
    private String elementId;

    /** Id propio del operando. */
    private UUID id;

    /** Alta del operando. */
    private Instant createdAt;

    /** Baja lógica: el grupo deja de contar para el desbloqueo. */
    private Instant deletedAt;

    /** Lugar dentro del grupo: el árbol se lee en el orden guardado (T-18.6). */
    private int position;

    /** Grupo anidado. */
    @TargetNode
    private GraphRule target;
}
