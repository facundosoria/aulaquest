package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.rules.RuleElementType;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

/**
 * Operando sección de una regla de sección (HU-58): la arista {@code REQUIRES}
 * entre secciones o subsecciones.
 */
@RelationshipProperties
@Getter
@Setter
@NoArgsConstructor
public class SectionOperand extends GraphEdge {

    /** Lugar dentro del grupo: el árbol se lee en el orden guardado (T-18.6). */
    private int position;

    /** Tipo explícito del elemento exigido; null en las reglas heredadas (V59). */
    private RuleElementType elementType;

    /** Sección o subsección requerida. */
    @TargetNode
    private GraphSection target;
}
