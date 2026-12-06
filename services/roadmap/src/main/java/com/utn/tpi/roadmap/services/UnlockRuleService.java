package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.dtos.RuleDtoMapper;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.rules.RuleTreeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Arma, valida y guarda las reglas de desbloqueo de nodos y secciones como
 * árbol (HU-58 y HU-59, T-59.1). Lo usa el editor del grafo para los dos PATCH
 * de reglas: el pedido en formato plano de siempre (un modo y una lista) y el
 * pedido con árbol terminan en el mismo {@link RuleGroup}.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class UnlockRuleService {

    /** Dónde se guardan los árboles. */
    private final RuleTreeStore store;

    /** Forma de la regla: grupos vacíos, XP negativo, repetidos y profundidad. */
    private final RuleTreeValidator validator;

    /** Prerrequisitos planos vigentes de cada nodo, para las reglas que aún no tienen árbol. */
    private final PrerequisiteReader nodeReader;

    /** Requisitos planos vigentes de cada unidad, para las reglas que aún no tienen árbol. */
    private final SectionPrerequisiteReader sectionReader;

    /** Nodos vigentes, para dejar fuera de las lecturas las hojas dadas de baja. */
    private final NodeRepository nodes;

    /** Unidades vigentes, para dejar fuera de las lecturas las hojas dadas de baja. */
    private final SectionRepository sections;

    /**
     * Árbol pedido en un PATCH de reglas. Si viene {@code rule} manda el árbol; si no,
     * el modo y la lista plana forman un árbol de un solo grupo. Una lista plana vacía
     * quita las reglas y no necesita modo: es la forma de borrar el árbol y las aristas.
     * @param mode modo del pedido plano; opcional si la lista viene vacía
     * @param flatIds elementos del pedido plano; vacía = quitar las reglas
     * @param rule árbol del pedido, o nulo
     * @return el árbol pedido; vacío si el pedido quita todas las reglas
     * @throws ApiException 400 si falta la lista y tampoco hay árbol, o si el árbol está mal formado
     */
    public RuleGroup fromRequest(PrerequisiteMode mode, List<UUID> flatIds, RuleDto rule) {
        if (rule != null) {
            return RuleDtoMapper.toDomain(rule);
        }
        if (flatIds == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.request-incomplete");
        }
        if (flatIds.isEmpty()) {
            return new RuleGroup(mode, null, List.of());
        }
        if (mode == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.request-incomplete");
        }
        return RuleGroup.ofLegacy(mode, flatIds);
    }

    /**
     * Valida que el árbol se pueda guardar. Una regla totalmente vacía no se valida: significa
     * quitar las reglas del elemento. El XP mínimo se guarda y el gate lo evalúa (T-58.1, T-20.2).
     * @param tree árbol pedido
     * @throws ApiException 400 si la forma es inválida, por ejemplo con XP mínimo negativo
     */
    public void requireSavable(RuleGroup tree) {
        if (tree.isEmpty()) {
            return;
        }
        validator.validateShape(tree);
    }

    /**
     * Regla vigente de un nodo: el árbol guardado o, si nunca se guardó uno, la lista plana de hoy.
     * @param nodeId nodo
     * @param mode modo actual del nodo
     * @return la regla, vacía si el nodo no tiene
     */
    public RuleGroup nodeRule(UUID nodeId, PrerequisiteMode mode) {
        return store.find(nodeId, RuleOwnerType.NODE)
                .orElseGet(() -> RuleGroup.ofLegacy(mode, nodeReader.prerequisitesOf(nodeId)));
    }

    /**
     * Regla vigente de una sección: el árbol guardado o, si nunca se guardó uno, la lista plana de hoy.
     * @param sectionId sección
     * @param mode modo actual de la sección
     * @return la regla, vacía si la sección no tiene
     */
    public RuleGroup sectionRule(UUID sectionId, PrerequisiteMode mode) {
        return store.find(sectionId, RuleOwnerType.SECTION)
                .orElseGet(() -> RuleGroup.ofLegacy(mode, sectionReader.prerequisitesOf(sectionId)));
    }

    /**
     * Guarda la regla del dueño. Solo se guarda un árbol cuando la regla es más que un modo y una
     * lista plana; las reglas planas viven en las aristas planas, que siguen siendo su única fuente.
     * Una regla plana o vacía borra el árbol que hubiera.
     * @param ownerId nodo o sección dueño
     * @param type tipo de dueño
     * @param courseCohortId cohorte del curso del dueño (RF-NFR-01)
     * @param tree regla a guardar
     */
    public void save(UUID ownerId, RuleOwnerType type, UUID courseCohortId, RuleGroup tree) {
        if (isStructured(tree, type == RuleOwnerType.SECTION
                ? RuleElementType.SECTION : RuleElementType.NODE)) {
            store.replace(ownerId, type, courseCohortId, tree);
        } else {
            store.clear(ownerId, type);
        }
    }

    /**
     * Suma un elemento como hoja del grupo raíz del árbol guardado de un dueño. Es lo que pasa cuando
     * el editor agrega un prerrequisito suelto a un nodo que ya tiene un árbol: el pedido tiene que
     * valer en el gate, que lee el árbol. Sin árbol no hace nada, porque rige la arista plana.
     * @param ownerId nodo o sección dueño
     * @param type tipo de dueño
     * @param courseCohortId cohorte del curso del dueño
     * @param elementId nodo o sección que pasa a ser requisito
     */
    public void appendToRoot(UUID ownerId, RuleOwnerType type, UUID courseCohortId, UUID elementId) {
        store.find(ownerId, type)
                .filter(tree -> !tree.leaves().contains(elementId))
                .ifPresent(tree -> {
                    List<RuleNode> operands = new ArrayList<>(tree.operands());
                    operands.add(new RuleLeaf(elementId));
                    store.replace(ownerId, type, courseCohortId, new RuleGroup(tree.op(), tree.minXp(), operands));
                });
    }

    /**
     * Árbol de la regla de cada nodo, para las lecturas del editor (HU-59). Es el árbol guardado
     * o, si el nodo tiene una regla plana, el grupo de un nivel que forman su modo y sus aristas:
     * el cliente siempre lee la regla con el mismo formato. Las hojas de nodos dados de baja no
     * viajan, y un nodo sin prerrequisitos no trae regla.
     * @param roadmapNodes nodos a leer
     * @param flatPrerequisites prerrequisitos planos vigentes por nodo
     * @return la regla de cada nodo que tiene una; falta la clave si no
     */
    public Map<UUID, RuleDto> nodeRulesOf(Collection<Node> roadmapNodes, Map<UUID, List<UUID>> flatPrerequisites) {
        Map<UUID, PrerequisiteMode> modes = new LinkedHashMap<>();
        roadmapNodes.forEach(node -> modes.put(node.getId(), node.getPrerequisiteMode()));
        return rulesOf(RuleOwnerType.NODE, modes, flatPrerequisites);
    }

    /**
     * Árbol de la regla de cada unidad, con el mismo criterio que {@link #nodeRulesOf}.
     * @param roadmapSections unidades a leer
     * @param flatPrerequisites requisitos planos vigentes por unidad
     * @return la regla de cada unidad que tiene una; falta la clave si no
     */
    public Map<UUID, RuleDto> sectionRulesOf(Collection<Section> roadmapSections,
                                             Map<UUID, List<UUID>> flatPrerequisites) {
        Map<UUID, PrerequisiteMode> modes = new LinkedHashMap<>();
        roadmapSections.forEach(section -> modes.put(section.getId(), section.getPrerequisiteMode()));
        return rulesOf(RuleOwnerType.SECTION, modes, flatPrerequisites);
    }

    /**
     * Árbol de la regla de un solo nodo, para las respuestas que devuelven un nodo.
     * @param nodeId nodo
     * @param mode modo actual del nodo
     * @param flatIds prerrequisitos planos vigentes del nodo, ya leídos
     * @return la regla, o nulo si el nodo no tiene prerrequisitos
     */
    public RuleDto nodeRuleDto(UUID nodeId, PrerequisiteMode mode, List<UUID> flatIds) {
        Map<UUID, PrerequisiteMode> modes = new LinkedHashMap<>();
        modes.put(nodeId, mode);
        return rulesOf(RuleOwnerType.NODE, modes, Map.of(nodeId, flatIds)).get(nodeId);
    }

    private Map<UUID, RuleDto> rulesOf(RuleOwnerType type, Map<UUID, PrerequisiteMode> modeByOwner,
                                       Map<UUID, List<UUID>> flatPrerequisites) {
        Map<UUID, RuleGroup> stored = store.findAll(modeByOwner.keySet(), type);
        Map<UUID, RuleGroup> rules = new LinkedHashMap<>();
        modeByOwner.forEach((ownerId, mode) -> rules.put(ownerId, stored.containsKey(ownerId)
                ? stored.get(ownerId)
                : RuleGroup.ofLegacy(mode, flatPrerequisites.getOrDefault(ownerId, List.of()))));
        RuleElementType fallback = type == RuleOwnerType.SECTION ? RuleElementType.SECTION : RuleElementType.NODE;
        Set<UUID> nodeLeaves = new LinkedHashSet<>();
        Set<UUID> sectionLeaves = new LinkedHashSet<>();
        rules.values().forEach(rule -> rule.leafNodes(fallback).forEach(leaf -> {
            if (leaf.effectiveElementType(fallback) == RuleElementType.SECTION) {
                sectionLeaves.add(leaf.elementId());
            } else {
                nodeLeaves.add(leaf.elementId());
            }
        }));
        Set<UUID> aliveNodes = aliveAmong(RuleOwnerType.NODE, nodeLeaves);
        Set<UUID> aliveSections = aliveAmong(RuleOwnerType.SECTION, sectionLeaves);
        Map<UUID, RuleDto> result = new LinkedHashMap<>();
        rules.forEach((ownerId, rule) -> {
            RuleGroup pruned = rule.prune(fallback, aliveNodes::contains, aliveSections::contains);
            if (!pruned.isEmpty()) {
                result.put(ownerId, RuleDtoMapper.toDto(pruned));
            }
        });
        return result;
    }

    private Set<UUID> aliveAmong(RuleOwnerType type, Set<UUID> elementIds) {
        if (elementIds.isEmpty()) {
            return Set.of();
        }
        return type == RuleOwnerType.NODE
                ? nodes.findAllById(elementIds).stream().map(NodeEntity::getId).collect(Collectors.toSet())
                : sections.findAllById(elementIds).stream().map(SectionEntity::getId).collect(Collectors.toSet());
    }

    /**
     * DTO de la regla para la respuesta.
     * @param tree regla guardada
     * @return el árbol, o nulo si la regla está vacía
     */
    public RuleDto toDto(RuleGroup tree) {
        return tree.isEmpty() ? null : RuleDtoMapper.toDto(tree);
    }

    /**
     * Indica si la regla es más que un grupo plano: grupos anidados o XP mínimo. Sirve para
     * dejar en el log de edición que cambió la regla y no solo el modo o la lista.
     * @param tree regla
     * @return true si no se puede expresar como un modo más una lista plana
     */
    public boolean isStructured(RuleGroup tree) {
        return isStructured(tree, null);
    }

    /**
     * Indica si la regla necesita guardarse como árbol porque una lista plana perdería algo:
     * grupos anidados, XP mínimo o una hoja de otro tipo que el dueño. Una hoja de nodo en
     * una regla de unidad (o al revés) no cabe en las aristas planas, que solo unen elementos
     * del mismo tipo.
     * @param tree regla
     * @param ownerType tipo del dueño de la regla; nulo para considerar cualquier hoja tipada
     * @return true si hay que guardar el árbol
     */
    public boolean isStructured(RuleGroup tree, RuleElementType ownerType) {
        return tree.depth() > 1 || tree.minXp() != null
                || tree.operands().stream().anyMatch(operand -> ownerType == null
                        ? hasExplicitType(operand)
                        : hasForeignType(operand, ownerType));
    }

    private static boolean hasExplicitType(RuleNode node) {
        if (node instanceof RuleLeaf leaf) {
            return leaf.elementType() != null;
        }
        return ((RuleGroup) node).operands().stream().anyMatch(UnlockRuleService::hasExplicitType);
    }

    private static boolean hasForeignType(RuleNode node, RuleElementType ownerType) {
        if (node instanceof RuleLeaf leaf) {
            return leaf.elementType() != null && leaf.elementType() != ownerType;
        }
        return ((RuleGroup) node).operands().stream()
                .anyMatch(operand -> hasForeignType(operand, ownerType));
    }
}
