package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.rules.RuleGroup;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Foto de la estructura vigente de un roadmap tal como está en Postgres
 * (T-18.3): lo que {@link RoadmapGraphMapper} copia a Neo4j.
 *
 * @param roadmap datos del roadmap
 * @param sections unidades vigentes, cada una con sus nodos y reglas
 * @param relations relaciones informativas entre piezas vigentes
 * @param hiddenTypes tipos de relación ocultos en el mapa
 * @param deletedIds unidades y nodos dados de baja, para marcarlos en Neo4j
 */
@SuppressWarnings("PMD.CommentSize")
public record RoadmapSnapshot(RoadmapData roadmap, List<SectionData> sections, List<RelationData> relations,
                              Set<RelationType> hiddenTypes, Set<UUID> deletedIds) {

    /**
     * Datos propios del roadmap.
     *
     * @param id roadmap
     * @param courseCohortId cohorte del curso
     * @param primary si es el principal del curso
     * @param name nombre visible
     * @param archived si el curso está archivado
     * @param createdAt alta del roadmap
     */
    @SuppressWarnings("PMD.CommentSize")
    public record RoadmapData(UUID id, UUID courseCohortId, boolean primary, String name, boolean archived,
                              Instant createdAt) {
    }

    /**
     * Una unidad con su regla y sus nodos.
     *
     * @param section unidad (sin los nodos, que van aparte con su regla)
     * @param createdAt alta de la unidad
     * @param rule regla efectiva; vacía si no pide nada
     * @param nodes nodos vigentes de la unidad
     * @param flat su forma plana en Postgres (T-18.6)
     */
    public record SectionData(Section section, Instant createdAt, RuleGroup rule, List<NodeData> nodes,
                              FlatRules flat) {

        /**
         * Unidad sin forma plana: sin árbol guardado ni requisitos.
         *
         * @param unit unidad
         * @param since alta
         * @param effective regla efectiva
         * @param unitNodes nodos vigentes
         */
        public SectionData(Section unit, Instant since, RuleGroup effective, List<NodeData> unitNodes) {
            this(unit, since, effective, unitNodes, FlatRules.NONE);
        }
    }

    /**
     * Un nodo con su regla.
     *
     * @param node nodo
     * @param createdAt alta del nodo
     * @param rule regla efectiva; vacía si no pide nada
     * @param flat su forma plana en Postgres (T-18.6)
     */
    public record NodeData(Node node, Instant createdAt, RuleGroup rule, FlatRules flat) {

        /**
         * Nodo sin forma plana: sin árbol guardado ni requisitos.
         *
         * @param piece nodo
         * @param since alta
         * @param effective regla efectiva
         */
        public NodeData(Node piece, Instant since, RuleGroup effective) {
            this(piece, since, effective, FlatRules.NONE);
        }
    }

    /**
     * La regla como está guardada en Postgres, además de la efectiva: el
     * editor la lee así cuando la estructura se lee de Neo4j (T-18.6).
     * B4 conserva también el árbol sin podar para el gate.
     *
     * @param rawTree árbol guardado sin podar, o null si no hay
     * @param storedRule si hay un árbol guardado
     * @param requirementIds aristas planas, también hacia piezas de baja
     * @param edges las aristas planas hacia piezas vigentes, con su id
     */
    public record FlatRules(boolean storedRule, List<UUID> requirementIds, List<FlatEdge> edges,
                            RuleGroup rawTree) {

        /** Sin árbol guardado ni aristas planas. */
        public static final FlatRules NONE = new FlatRules(false, List.of(), List.of());

        /**
         * Compatibility constructor for snapshots without the B4 stored document.
         * @param stored whether a stored tree exists
         * @param requirements raw flat requirement IDs
         * @param flatEdges active flat edges
         */
        public FlatRules(boolean stored, List<UUID> requirements, List<FlatEdge> flatEdges) {
            this(stored, requirements, flatEdges, null);
        }

        /**
         * Copias defensivas.
         */
        public FlatRules {
            requirementIds = List.copyOf(requirementIds);
            edges = List.copyOf(edges);
        }
    }

    /**
     * Una arista plana de {@code node_prerequisite} o {@code section_prerequisite}.
     *
     * @param id arista
     * @param targetId pieza exigida
     * @param createdAt alta de la arista
     */
    public record FlatEdge(UUID id, UUID targetId, Instant createdAt) {
    }

    /**
     * Una relación informativa (los requires van en las reglas).
     *
     * @param id relación
     * @param element si une nodos o unidades
     * @param sourceId origen
     * @param targetId destino
     * @param type tipo del catálogo
     * @param label nombre propio o null
     * @param visible si el alumno ve la arista
     * @param createdAt alta, para listarlas en el orden de Postgres (T-18.6)
     */
    @SuppressWarnings("PMD.CommentSize")
    public record RelationData(UUID id, RelationElement element, UUID sourceId, UUID targetId, RelationType type,
                               String label, boolean visible, Instant createdAt) {

        /**
         * Relación sin fecha de alta conocida.
         *
         * @param relationId relación
         * @param kind si une nodos o unidades
         * @param from origen
         * @param to destino
         * @param relationType tipo del catálogo
         * @param name nombre propio o null
         * @param shown si el alumno ve la arista
         */
        public RelationData(UUID relationId, RelationElement kind, UUID from, UUID to, RelationType relationType,
                            String name, boolean shown) {
            this(relationId, kind, from, to, relationType, name, shown, null);
        }
    }
}
