package com.utn.tpi.roadmap.models;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Sección del roadmap: agrupa nodos en orden (RF-CUR-01).
 * El desbloqueo lo deciden los prerrequisitos de cada nodo, no la sección.
 */
@Value
@Builder
public class Section {

    /** Identificador. */
    private UUID id;

    /** Unidad que la contiene si es subsección (T-58.2); null en las raíces. */
    private UUID parentSectionId;

    /** Nombre visible. */
    private String name;

    /** Posición en el roadmap (MVP lineal). */
    private int sortOrder;

    /** Sección de Courses anclada (HU-36); null si la unidad es manual. */
    private UUID courseSectionId;

    /**
     * Visibilidad para el alumno (espejo de {@code is_visible} de Courses).
     * {@code false} oculta la unidad sin darla de baja: el docente la sigue
     * viendo y sus nodos se conservan. Las unidades manuales son visibles.
     */
    @Builder.Default
    private boolean visible = true;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    private Instant availableUntil;

    /** Bioma visual del mapa (RF-CUR-04); null = pradera en el front. */
    private Biome biome;

    /** Cómo combina sus prerrequisitos de unidad: todos (AND) o alguno (OR). */
    private PrerequisiteMode prerequisiteMode;

    /** Nodos en orden. */
    private List<Node> nodes;

    /**
     * Primer nodo que cumple el criterio.
     * @param criteria condición sobre el nodo
     * @return el nodo, si hay
     */
    public Optional<Node> findNode(Predicate<Node> criteria) {
        return nodes.stream().filter(criteria).findFirst();
    }
}
