package com.utn.tpi.roadmap.graph.model;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.RelationshipId;

import java.time.Instant;
import java.util.UUID;

/**
 * Propiedades de toda arista que el profesor ve y puede borrar (T-16.4).
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GraphEdge {

    // Solo se instancian las subclases (constructor protegido), que agregan el
    // @TargetNode. Los operandos de las reglas (que se dibujan como REQUIRES)
    // y las relaciones informativas del catálogo comparten id propio, nombre
    // visible, visibilidad y baja lógica.

    /** Id interno de Neo4j; no sale del módulo graph. */
    @RelationshipId
    private String elementId;

    /** Id propio, para borrar la arista desde el front (T-65.5). */
    private UUID id;

    /** Nombre visible de la arista; null = el nombre por defecto del tipo. */
    private String label;

    /** false = la arista no se dibuja para el alumno (HU-65). */
    private boolean visible = true;

    /** Alta de la arista. */
    private Instant createdAt;

    /** Baja lógica: la arista deja de contar y de dibujarse (DEC-005). */
    private Instant deletedAt;
}
