package com.utn.tpi.roadmap.graph.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

/**
 * Relación informativa del catálogo entre dos nodos (DEC-018): no bloquea.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class NodeRelation extends GraphEdge {

    /** Nodo destino de la relación. */
    @TargetNode
    private GraphNode target;
}
