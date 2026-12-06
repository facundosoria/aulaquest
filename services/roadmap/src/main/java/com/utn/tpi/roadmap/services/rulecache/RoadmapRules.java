package com.utn.tpi.roadmap.services.rulecache;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Foto de las reglas de un roadmap (T-18.4). Vacío en una consulta significa
 * que la foto no conoce la pieza y hay que leerla de la base.
 *
 * @param roadmapId roadmap de la foto
 * @param nodes reglas de cada nodo vigente
 * @param sections reglas de cada unidad vigente
 * @param knownNodeIds nodos del roadmap, también los dados de baja
 * @param knownSectionIds unidades del roadmap, también las dadas de baja
 * @param requirementSectionIds unidades vigentes y visibles, con su padre visible
 * @param sectionParents padre de cada subsección vigente (T-58.2)
 */
@SuppressWarnings("PMD.CommentSize")
public record RoadmapRules(UUID roadmapId, Map<UUID, OwnerRules> nodes, Map<UUID, OwnerRules> sections,
                           Set<UUID> knownNodeIds, Set<UUID> knownSectionIds, Set<UUID> requirementSectionIds,
                           Map<UUID, UUID> sectionParents) {

    // Conoce las piezas dadas de baja aunque no guarde sus reglas: la base
    // responde «no vigente» para ellas, y la foto tiene que responder igual.
    // Un id que no es del roadmap queda desconocido y va a la base.

    /**
     * Copias defensivas.
     */
    public RoadmapRules {
        nodes = Map.copyOf(nodes);
        sections = Map.copyOf(sections);
        knownNodeIds = Set.copyOf(knownNodeIds);
        knownSectionIds = Set.copyOf(knownSectionIds);
        requirementSectionIds = Set.copyOf(requirementSectionIds);
        sectionParents = Map.copyOf(sectionParents);
    }

    /**
     * Foto de un roadmap sin subsecciones.
     * @param id roadmap de la foto
     * @param nodeRules reglas de cada nodo vigente
     * @param sectionRules reglas de cada unidad vigente
     * @param nodeIds nodos del roadmap, también los dados de baja
     * @param sectionIds unidades del roadmap, también las dadas de baja
     * @param requirementIds unidades vigentes y visibles
     */
    public RoadmapRules(UUID id, Map<UUID, OwnerRules> nodeRules, Map<UUID, OwnerRules> sectionRules,
                        Set<UUID> nodeIds, Set<UUID> sectionIds, Set<UUID> requirementIds) {
        this(id, nodeRules, sectionRules, nodeIds, sectionIds, requirementIds, Map.of());
    }

    /**
     * Visible requirements must have an active, visible chain of ancestors.
     * @param visibleSections active sections marked visible
     * @param parents parent of each active subsection
     * @return sections whose complete ancestor chain is visible
     */
    static Set<UUID> visibleWithAncestors(Set<UUID> visibleSections, Map<UUID, UUID> parents) {
        return visibleSections.stream().filter(id -> visibleChain(id, visibleSections, parents))
                .collect(Collectors.toUnmodifiableSet());
    }

    private static boolean visibleChain(UUID id, Set<UUID> visible, Map<UUID, UUID> parents) {
        Set<UUID> visited = new HashSet<>();
        UUID current = id;
        while (current != null) {
            if (!visible.contains(current)) {
                return false;
            }
            if (!visited.add(current)) {
                throw new IllegalStateException("Cycle in projected section ancestry");
            }
            current = parents.get(current);
        }
        return true;
    }

    /**
     * Unidad que contiene a una subsección vigente.
     * @param sectionId unidad vigente del roadmap
     * @return el padre, o vacío si es raíz
     */
    public Optional<UUID> parentOf(UUID sectionId) {
        return Optional.ofNullable(sectionParents.get(sectionId));
    }

    /**
     * Reglas de un nodo vigente.
     * @param nodeId nodo
     * @return sus reglas, o vacío si no es un nodo vigente del roadmap
     */
    public Optional<OwnerRules> node(UUID nodeId) {
        return Optional.ofNullable(nodes.get(nodeId));
    }

    /**
     * Reglas de una unidad vigente.
     * @param sectionId unidad
     * @return sus reglas, o vacío si no es una unidad vigente del roadmap
     */
    public Optional<OwnerRules> section(UUID sectionId) {
        return Optional.ofNullable(sections.get(sectionId));
    }

    /**
     * Cuáles de estos nodos siguen vigentes.
     * @param nodeIds hojas de un árbol
     * @return los vigentes, o vacío si alguno no es del roadmap
     */
    public Optional<Set<UUID>> activeAmong(Collection<UUID> nodeIds) {
        if (!knownNodeIds.containsAll(nodeIds)) {
            return Optional.empty();
        }
        return Optional.of(nodeIds.stream().filter(nodes::containsKey).collect(Collectors.toSet()));
    }

    /**
     * Si una unidad exigida pesa en la regla.
     * @param sectionId unidad exigida
     * @return si es vigente y visible, o vacío si no es del roadmap
     */
    public Optional<Boolean> countsAsRequirement(UUID sectionId) {
        return knownSectionIds.contains(sectionId)
                ? Optional.of(requirementSectionIds.contains(sectionId))
                : Optional.empty();
    }

    /**
     * Todos los nodos y unidades que conoce, para el índice de la caché.
     * @return ids de nodos y unidades, también los dados de baja
     */
    public Set<UUID> ownerIds() {
        Set<UUID> all = new HashSet<>(knownNodeIds);
        all.addAll(knownSectionIds);
        return all;
    }
}
