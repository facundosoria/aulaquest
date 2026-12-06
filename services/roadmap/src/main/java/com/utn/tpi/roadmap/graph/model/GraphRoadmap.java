package com.utn.tpi.roadmap.graph.model;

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
 * Un mapa del curso en Neo4j (etiqueta {@code :Roadmap}, DEC-017, T-16.4).
 */
@Node("Roadmap")
@Getter
@Setter
@NoArgsConstructor
public class GraphRoadmap {

    // El curso es de Courses: no se modela un nodo :Course, alcanza con el id
    // de la cohorte. Un curso puede tener varios roadmaps y uno es el
    // principal (T-17.1); que haya uno solo por curso lo valida la aplicación,
    // porque Neo4j Community no tiene restricciones condicionales.

    /** Id compartido con la fila de roadmap en Postgres. */
    @Id
    private UUID id;

    /** Cohorte del curso al que pertenece. */
    private UUID courseCohortId;

    /** Roadmap principal del curso: el que resuelven las rutas por curso. */
    private boolean primary;

    /** Nombre visible (HU-57); null hasta que el profesor lo nombre. */
    private String name;

    /** Archivado junto con el curso. */
    private boolean archived;

    /** Alta del roadmap. */
    private Instant createdAt;

    /** Baja lógica: distinta de null = dado de baja (DEC-005). */
    private Instant deletedAt;

    /** Tipos de relación que el alumno no ve en el mapa (HU-65 CA3, T-65.5). */
    private List<RelationType> hiddenRelationTypes = new ArrayList<>();

    /** Secciones de primer nivel (relación {@code HAS_SECTION}). */
    @Relationship(type = "HAS_SECTION")
    private List<GraphSection> sections = new ArrayList<>();
}
