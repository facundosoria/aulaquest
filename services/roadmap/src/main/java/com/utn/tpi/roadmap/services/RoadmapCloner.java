package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapClone;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapSummary;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.UnlinkedElement;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.UnlinkedType;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.layout.RoadmapLayoutCloner;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Clona un roadmap (HU-71, T-71.1, DEC-017 G4/G8): unidades, nodos,
 * requisitos, reglas y relaciones con tipo, con ids nuevos y sin progreso.
 * Una sola transacción: si algo falla, no queda nada. La autorización la
 * hace el controller.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RoadmapCloner {

    /** Alta del roadmap destino con las reglas de T-57. */
    private final RoadmapManagementService management;

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Unidades. */
    private final SectionRepository sections;

    /** Nodos. */
    private final NodeRepository nodes;

    /** Requisitos planos entre nodos. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Requisitos planos entre unidades. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    /** Árboles de reglas guardados (V28). */
    private final RuleTreeStore ruleTrees;

    /** Guarda una regla como árbol o la deja plana. */
    private final UnlockRuleService rules;

    /** Relaciones con tipo y tipos ocultos (V38). */
    private final TypedRelationCloner typedRelations;

    /** Copia y remapeo del layout visual. */
    private final RoadmapLayoutCloner layouts;

    /**
     * Lo que se va armando: el roadmap destino y los ids viejos → nuevos.
     * @param roadmap roadmap destino
     * @param keepAnchors mismo curso: conserva las anclas a Courses
     * @param sectionIds unidad original → copia
     * @param nodeIds nodo original → copia
     * @param unlinked lo que perdió el ancla a Courses
     */
    private record Copy(RoadmapEntity roadmap, boolean keepAnchors, Map<UUID, UUID> sectionIds,
                        Map<UUID, UUID> nodeIds, List<UnlinkedElement> unlinked) {
    }

    /**
     * Copia el roadmap al curso destino, que queda principal solo si no tenía
     * roadmaps. Solo lo vigente; nada de progreso, historial ni insignias.
     * Sobrecarga de soporte y testing sin actor; en producción usar la sobrecarga con actor.
     * @param source roadmap original, con su curso
     * @param targetCourseId curso destino
     * @param name nombre de la copia, libre en el curso destino
     * @return la copia y lo que quedó sin ancla a Courses
     */
    @Transactional
    public RoadmapClone cloneRoadmap(RoadmapRef source, UUID targetCourseId, String name) {
        return cloneRoadmap(source, targetCourseId, name, null, null);
    }

    /**
     * Copia un roadmap y permite elegir el origen de las unidades del destino.
     * Sobrecarga de soporte y testing sin actor; en producción usar la sobrecarga con actor.
     * @param source roadmap original, con su curso
     * @param targetCourseId curso destino
     * @param name nombre de la copia
     * @param sectionSource origen explícito, o null para heredar
     * @return la copia y lo que quedó sin ancla a Courses
     */
    @Transactional
    public RoadmapClone cloneRoadmap(RoadmapRef source, UUID targetCourseId, String name,
                                     SectionSource sectionSource) {
        return cloneRoadmap(source, targetCourseId, name, sectionSource, null);
    }

    /**
     * Copia un roadmap registrando al actor que ejecuta la operación.
     * @param source roadmap original, con su curso
     * @param targetCourseId curso destino
     * @param name nombre de la copia
     * @param sectionSource origen explícito, o null para heredar
     * @param actor editor autenticado
     * @return la copia y lo que quedó sin ancla a Courses
     */
    @Transactional
    public RoadmapClone cloneRoadmap(RoadmapRef source, UUID targetCourseId, String name,
                                     SectionSource sectionSource, UUID actor) {
        // Se clona en Postgres, la fuente de verdad de hoy. Pendiente (T-18.3): cuando
        // exista la escritura doble, el clonado también escribe en Neo4j.
        RoadmapEntity original = roadmaps.findById(source.requireRoadmapId()).orElseThrow(source::notFound);
        RoadmapEntity target = management.open(targetCourseId, name);
        target.setProgressScope(original.getProgressScope());
        target.setSectionSource(sectionSource == null ? original.getSectionSource() : sectionSource);
        Copy copy = new Copy(target, targetCourseId.equals(original.getCourseCohortId()),
                new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>());
        copySections(sections.findByRoadmapOrderBySortOrderAsc(original), copy);
        copyNodeEdges(copy.nodeIds());
        copySectionEdges(copy.sectionIds());
        Map<UUID, UUID> relationIds = typedRelations.copy(original.getId(), target.getId(),
                copy.nodeIds(), copy.sectionIds());
        Map<UUID, UUID> elements = new HashMap<>(copy.nodeIds());
        elements.putAll(copy.sectionIds());
        copyRules(copy.nodeIds(), elements, RuleOwnerType.NODE, targetCourseId);
        copyRules(copy.sectionIds(), elements, RuleOwnerType.SECTION, targetCourseId);
        layouts.copy(source, RoadmapRef.of(target), copy.nodeIds(), copy.sectionIds(), relationIds, actor);
        return new RoadmapClone(RoadmapSummary.from(roadmaps.saveAndFlush(target)), List.copyOf(copy.unlinked()));
    }

    /**
     * Unidades vigentes: primero las raíces y después, nivel por nivel, cada
     * subsección dentro de la copia de su padre (T-58.2). Las posiciones de
     * las zonas son relativas a sus hermanas, así que el orden global no sirve.
     * @param units unidades vigentes del original
     * @param copy lo que se va armando
     */
    private void copySections(List<SectionEntity> units, Copy copy) {
        Map<UUID, SectionEntity> twins = new HashMap<>();
        List<SectionEntity> level = units.stream().filter(section -> !section.isSubsection()).toList();
        while (!level.isEmpty()) {
            level.forEach(section -> twins.put(section.getId(),
                    copySection(section, twins.get(section.parentSectionId()), copy)));
            Set<UUID> copied = level.stream().map(SectionEntity::getId).collect(Collectors.toSet());
            level = units.stream().filter(zone -> copied.contains(zone.parentSectionId())).toList();
        }
    }

    private SectionEntity copySection(SectionEntity section, SectionEntity parentTwin, Copy copy) {
        SectionEntity twin = new SectionEntity();
        twin.setRoadmap(copy.roadmap());
        twin.setParentSection(parentTwin);
        twin.setName(section.getName());
        twin.setSortOrder(section.getSortOrder());
        twin.setBiome(section.getBiome());
        twin.setPrerequisiteMode(section.getPrerequisiteMode());
        twin.setVisible(section.isVisible());
        twin.setAvailableFrom(section.getAvailableFrom());
        twin.setAvailableUntil(section.getAvailableUntil());
        twin.setCourseSectionId(copy.keepAnchors() ? section.getCourseSectionId() : null);
        sections.save(twin);
        copy.sectionIds().put(section.getId(), twin.getId());
        if (section.getCourseSectionId() != null && !copy.keepAnchors()) {
            copy.unlinked().add(new UnlinkedElement(UnlinkedType.SECTION, twin.getId(), twin.getName()));
        }
        nodes.findBySectionOrderBySortOrderAsc(section).forEach(node -> copyNode(node, twin, copy));
        return twin;
    }

    private void copyNode(NodeEntity node, SectionEntity section, Copy copy) {
        NodeEntity twin = new NodeEntity();
        twin.setSection(section);
        twin.setType(node.getType());
        twin.setName(node.getName());
        twin.setSortOrder(node.getSortOrder());
        twin.setChallengeId(node.getChallengeId());
        twin.setMandatory(node.isMandatory());
        twin.setLivesPolicy(node.getLivesPolicy());
        twin.setPrerequisiteMode(node.getPrerequisiteMode());
        twin.setAvailable(node.isAvailable());
        twin.setChallengeUnavailable(node.isChallengeUnavailable());
        twin.setChallengePublished(node.isChallengePublished());
        twin.setContentId(copy.keepAnchors() ? node.getContentId() : null);
        twin.setIconKey(node.getIconKey());
        twin.setDescription(node.getDescription());
        twin.setDifficulty(node.getDifficulty());
        twin.setResourceUrl(node.getResourceUrl());
        twin.setResourceType(node.getResourceType());
        if (twin.getType() == NodeType.CONTENT && !twin.hasMaterial()) {
            // La copia sin material no puede nacer iniciable (F-06/F-07).
            twin.setAvailable(false);
        }
        twin.setPositionX(node.getPositionX());
        twin.setPositionY(node.getPositionY());
        twin.setBiome(node.getBiome());
        twin.setAvailableFrom(node.getAvailableFrom());
        twin.setAvailableUntil(node.getAvailableUntil());
        twin.setAllowedRetries(node.getAllowedRetries());
        twin.setTimeLimitMinutes(node.getTimeLimitMinutes());
        // null hereda del Motor; la cadena vacía prohíbe todos los efectos.
        twin.setAllowedItemEffects(node.getAllowedItemEffects());
        twin.setItemEffectsDecided(node.isItemEffectsDecided());
        // Los overrides de IA son del nodo, no del curso: la copia tiene que conservar
        // `false`/`true`/`null` de la marca y la lista de asistentes (o su ausencia).
        twin.setUsesAi(node.getUsesAi());
        twin.setAiMode(node.getAiMode());
        twin.setAgentLevel(node.getAgentLevel());
        twin.setAiRoles(node.getAiRoles());
        nodes.save(twin);
        copy.nodeIds().put(node.getId(), twin.getId());
        if (node.getContentId() != null && !copy.keepAnchors()) {
            copy.unlinked().add(new UnlinkedElement(UnlinkedType.NODE, twin.getId(), twin.getName()));
        }
    }

    /**
     * Requisitos entre nodos, traducidos a la copia. Una arista hacia algo que
     * no se copió (dado de baja) se descarta: nunca apunta al original.
     * @param nodeIds nodo original → copia
     */
    private void copyNodeEdges(Map<UUID, UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return;
        }
        nodePrerequisites.findByNodeIdIn(nodeIds.keySet()).stream()
                .filter(edge -> nodeIds.containsKey(edge.getPrerequisiteNodeId()))
                .forEach(edge -> nodePrerequisites.save(nodeEdge(nodeIds.get(edge.getNodeId()),
                        nodeIds.get(edge.getPrerequisiteNodeId()))));
    }

    /**
     * Requisitos entre unidades, traducidos a la copia como los de nodos.
     * @param sectionIds unidad original → copia
     */
    private void copySectionEdges(Map<UUID, UUID> sectionIds) {
        if (sectionIds.isEmpty()) {
            return;
        }
        sectionPrerequisites.findBySectionIdIn(sectionIds.keySet()).stream()
                .filter(edge -> sectionIds.containsKey(edge.getPrerequisiteSectionId()))
                .forEach(edge -> sectionPrerequisites.save(sectionEdge(sectionIds.get(edge.getSectionId()),
                        sectionIds.get(edge.getPrerequisiteSectionId()))));
    }

    /**
     * Árboles AND/OR guardados (V28), con cada hoja traducida a la copia.
     * @param ids dueño o elemento original → copia
     * @param elements todos los nodos y secciones originales → copia
     * @param type nodos o unidades
     * @param targetCourseId curso destino (cohorte de las filas nuevas)
     */
    private void copyRules(Map<UUID, UUID> ids, Map<UUID, UUID> elements, RuleOwnerType type, UUID targetCourseId) {
        if (ids.isEmpty()) {
            return;
        }
        ruleTrees.findAll(ids.keySet(), type).forEach((owner, tree) ->
                rules.save(ids.get(owner), type, targetCourseId, relink(tree.prune(elements::containsKey), elements)));
    }

    /**
     * Mismo árbol con las hojas apuntando a la copia.
     * @param group grupo original, sin hojas fuera del mapa
     * @param ids elemento original → copia
     * @return el grupo traducido
     */
    private static RuleGroup relink(RuleGroup group, Map<UUID, UUID> ids) {
        List<RuleNode> operands = group.operands().stream()
                .<RuleNode>map(operand -> operand instanceof RuleLeaf leaf
                        ? new RuleLeaf(ids.get(leaf.elementId()), leaf.elementType())
                        : relink((RuleGroup) operand, ids))
                .toList();
        return new RuleGroup(group.op(), group.minXp(), operands);
    }

    private static NodePrerequisiteEntity nodeEdge(UUID nodeId, UUID prerequisiteId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteId);
        return edge;
    }

    private static SectionPrerequisiteEntity sectionEdge(UUID sectionId, UUID prerequisiteId) {
        SectionPrerequisiteEntity edge = new SectionPrerequisiteEntity();
        edge.setSectionId(sectionId);
        edge.setPrerequisiteSectionId(prerequisiteId);
        return edge;
    }
}
