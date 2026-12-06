package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.rules.RuleElementType;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

/**
 * Operando nodo de una regla: lo que se dibuja como arista {@code REQUIRES}.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class NodeOperand extends GraphEdge {

    /** Lugar dentro del grupo: el árbol se lee en el orden guardado (T-18.6). */
    private int position;

    /** Tipo explícito del elemento exigido; null en las reglas heredadas (V59). */
    private RuleElementType elementType;

    /** Nodo requerido. */
    @TargetNode
    private GraphNode target;
}
