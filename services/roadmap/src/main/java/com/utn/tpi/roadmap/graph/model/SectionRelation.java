package com.utn.tpi.roadmap.graph.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

/**
 * Relación informativa del catálogo entre dos secciones (DEC-018): no bloquea.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class SectionRelation extends GraphEdge {

    /** Sección o subsección destino de la relación. */
    @TargetNode
    private GraphSection target;
}
