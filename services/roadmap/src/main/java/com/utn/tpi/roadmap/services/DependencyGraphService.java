package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Único lugar que decide si una regla cierra un ciclo, mezclando nodos y
 * secciones en un mismo grafo. Incluye la contención de subsecciones:
 * <ul>
 *   <li>completar una unidad exige entrar a ella y completar sus nodos
 *       obligatorios, también los de sus subsecciones;</li>
 *   <li>entrar a una subsección exige entrar a su unidad padre;</li>
 *   <li>completar un nodo exige entrar a su unidad.</li>
 * </ul>
 * Desde que un prerrequisito puede estar antes o después en el orden, y
 * cualquier nivel puede exigir a cualquier otro, esta es la única red.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class DependencyGraphService {

    /** Aristas planas entre nodos. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Aristas planas entre unidades. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    /** Reglas guardadas, que pueden mezclar hojas de nodo y de sección. */
    private final RuleTreeStore ruleTrees;

    /** Nodos, para sus aristas, su unidad y si son obligatorios. */
    private final NodeRepository nodes;

    /** Unidades, para el padre, las subsecciones y sus nodos. */
    private final SectionRepository sections;

    /** Paso de una unidad: entrar o completarla. Los nodos solo se completan. */
    private enum Step {
        /** Todavía no se entró a la unidad. */
        ENTER,
        /** Ya se entró y se completaron sus nodos obligatorios. */
        COMPLETE
    }

    /**
     * Elemento del grafo: un nodo o una sección en un paso. Los nodos y las
     * secciones viven en tablas distintas, así que el tipo forma parte de la
     * identidad.
     * @param type tipo del elemento
     * @param id identificador
     * @param step paso del elemento
     */
    private record Element(RuleElementType type, UUID id, Step step) {
    }

    /**
     * Rechaza la regla si alguna de sus hojas puede alcanzar al dueño.
     * @param ownerType tipo del dueño de la regla
     * @param ownerId dueño de la regla
     * @param tree regla propuesta
     * @param errorCode código de error del contrato del dueño
     * @throws ApiException 409 si la regla cierra un ciclo
     */
    @Transactional(readOnly = true)
    public void assertNoCycle(RuleOwnerType ownerType, UUID ownerId, RuleGroup tree, String errorCode) {
        for (RuleLeaf leaf : tree.leafNodes(elementTypeOf(ownerType))) {
            if (reachesOwner(ownerType, ownerId, leaf)) {
                throw new ApiException(HttpStatus.CONFLICT, errorCode, ownerId, leaf.elementId());
            }
        }
    }

    /**
     * Indica si la regla propuesta cierra un ciclo.
     * @param ownerType tipo del dueño de la regla
     * @param ownerId dueño de la regla
     * @param tree regla propuesta
     * @return true si alguna hoja alcanza al dueño
     */
    @Transactional(readOnly = true)
    public boolean closesCycle(RuleOwnerType ownerType, UUID ownerId, RuleGroup tree) {
        return tree.leafNodes(elementTypeOf(ownerType)).stream()
                .anyMatch(leaf -> reachesOwner(ownerType, ownerId, leaf));
    }

    /**
     * Indica si una arista de nodo cierra un ciclo en el grafo mezclado. Es la
     * forma que usan los endpoints de aristas sueltas, que solo conocen nodos.
     * @param nodeId nodo que exigiría el prerrequisito
     * @param prerequisiteNodeId nodo que pasaría a ser su prerrequisito
     * @return true si la arista cierra un ciclo, incluido el autociclo
     */
    @Transactional(readOnly = true)
    public boolean closesCycle(UUID nodeId, UUID prerequisiteNodeId) {
        return reaches(new Element(RuleElementType.NODE, prerequisiteNodeId, Step.COMPLETE),
                new Element(RuleElementType.NODE, nodeId, Step.COMPLETE));
    }

    /**
     * Cierre transitivo de los prerrequisitos de una lista de nodos, mezclando
     * las aristas planas y las hojas de las reglas guardadas.
     * @param roots nodos de partida
     * @return los nodos alcanzables, sin repetir
     */
    @Transactional(readOnly = true)
    public Set<UUID> transitiveNodePrerequisites(Set<UUID> roots) {
        Set<UUID> visited = new HashSet<>();
        Set<Element> seen = new HashSet<>();
        Deque<Element> pending = new ArrayDeque<>();
        roots.forEach(id -> pending.push(new Element(RuleElementType.NODE, id, Step.COMPLETE)));
        while (!pending.isEmpty()) {
            Element current = pending.pop();
            if (!seen.add(current)) {
                continue;
            }
            if (current.type() == RuleElementType.NODE) {
                visited.add(current.id());
            }
            dependenciesOf(current).forEach(pending::push);
        }
        return visited;
    }

    private boolean reachesOwner(RuleOwnerType ownerType, UUID ownerId, RuleLeaf leaf) {
        Element start = new Element(leaf.effectiveElementType(elementTypeOf(ownerType)),
                leaf.elementId(), Step.COMPLETE);
        if (ownerType == RuleOwnerType.NODE) {
            return reaches(start, new Element(RuleElementType.NODE, ownerId, Step.COMPLETE));
        }
        return reaches(start, new Element(RuleElementType.SECTION, ownerId, Step.ENTER))
                || reaches(start, new Element(RuleElementType.SECTION, ownerId, Step.COMPLETE));
    }

    private boolean reaches(Element start, Element target) {
        Set<Element> visited = new HashSet<>();
        Deque<Element> pending = new ArrayDeque<>();
        pending.push(start);
        while (!pending.isEmpty()) {
            Element current = pending.pop();
            if (current.equals(target)) {
                return true;
            }
            if (visited.add(current)) {
                dependenciesOf(current).forEach(pending::push);
            }
        }
        return false;
    }

    /**
     * Requisitos directos de un elemento, con las aristas planas, las hojas de
     * la regla guardada y la contención entre nodos y unidades.
     * @param element nodo o sección, en su paso
     * @return sus requisitos directos
     */
    private List<Element> dependenciesOf(Element element) {
        List<Element> dependencies = new ArrayList<>();
        if (element.type() == RuleElementType.NODE) {
            dependencies.addAll(nodeDependencies(element.id()));
            sectionOf(element.id()).ifPresent(section -> dependencies.add(
                    new Element(RuleElementType.SECTION, section.getId(), Step.ENTER)));
        } else {
            dependencies.addAll(sectionDependencies(element.id(), element.step()));
            if (element.step() == Step.COMPLETE) {
                dependencies.add(new Element(RuleElementType.SECTION, element.id(), Step.ENTER));
                directSubsectionsOf(element.id()).forEach(subsection -> dependencies.add(
                        new Element(RuleElementType.SECTION, subsection.getId(), Step.COMPLETE)));
                mandatoryNodesOf(element.id()).forEach(node -> dependencies.add(
                        new Element(RuleElementType.NODE, node.getId(), Step.COMPLETE)));
            }
        }
        return dependencies;
    }

    private List<Element> nodeDependencies(UUID nodeId) {
        List<Element> dependencies = new ArrayList<>();
        nodePrerequisites.findByNodeId(nodeId).stream()
                .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                .map(id -> new Element(RuleElementType.NODE, id, Step.COMPLETE))
                .forEach(dependencies::add);
        ruleTrees.find(nodeId, RuleOwnerType.NODE)
                .ifPresent(tree -> tree.leafNodes(RuleElementType.NODE).stream()
                        .map(leaf -> new Element(leaf.effectiveElementType(RuleElementType.NODE),
                                leaf.elementId(), Step.COMPLETE))
                        .forEach(dependencies::add));
        return dependencies;
    }

    private List<Element> sectionDependencies(UUID sectionId, Step step) {
        List<Element> dependencies = new ArrayList<>();
        sectionPrerequisites.findBySectionId(sectionId).stream()
                .map(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                .map(id -> new Element(RuleElementType.SECTION, id, Step.COMPLETE))
                .forEach(dependencies::add);
        ruleTrees.find(sectionId, RuleOwnerType.SECTION)
                .ifPresent(tree -> tree.leafNodes(RuleElementType.SECTION).stream()
                        .map(leaf -> new Element(leaf.effectiveElementType(RuleElementType.SECTION),
                                leaf.elementId(), Step.COMPLETE))
                        .forEach(dependencies::add));
        if (step == Step.ENTER) {
            sections.findById(sectionId)
                    .map(SectionEntity::getParentSection)
                    .ifPresent(parent -> dependencies.add(
                            new Element(RuleElementType.SECTION, parent.getId(), Step.ENTER)));
        }
        return dependencies;
    }

    private Optional<SectionEntity> sectionOf(UUID nodeId) {
        return nodes.findById(nodeId).map(NodeEntity::getSection);
    }

    private List<NodeEntity> mandatoryNodesOf(UUID sectionId) {
        return sections.findById(sectionId)
                .map(section -> {
                    List<NodeEntity> mandatory = new ArrayList<>(section.getNodes().stream()
                            .filter(CompletionCountability::isUnitCompletionRequirement)
                            .toList());
                    section.descendants().forEach(zone -> mandatory.addAll(zone.getNodes().stream()
                            .filter(CompletionCountability::isUnitCompletionRequirement)
                            .toList()));
                    return mandatory;
                })
                .orElse(List.of());
    }

    private List<SectionEntity> directSubsectionsOf(UUID sectionId) {
        return sections.findById(sectionId).map(SectionEntity::getSubsections).orElse(List.of());
    }

    private static RuleElementType elementTypeOf(RuleOwnerType ownerType) {
        return ownerType == RuleOwnerType.SECTION ? RuleElementType.SECTION : RuleElementType.NODE;
    }
}
