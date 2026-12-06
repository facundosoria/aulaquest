package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.ProblemCode;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureProblem;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureValidation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Valida que el roadmap tenga inicio y fin en cada unidad, que todo nodo
 * tenga camino desde el inicio (HU-64, T-64.2) y que conserve un nodo de
 * recuperación de vida.
 */
@Service
@RequiredArgsConstructor
public class RoadmapStructureValidator {

    // El inicio se conecta solo con los nodos que no piden nada y el fin con
    // los que nadie pide (decisión D2 de T-64.1), y no se permiten ciclos. Un
    // nodo se queda sin camino cuando exige algo que nadie puede completar:
    // en la práctica, un nodo que se dio de baja después. El cálculo sigue la
    // misma regla que el gate: el árbol guardado se poda de hojas caídas y la
    // lista plana no (con AND, un requisito caído la bloquea para siempre).

    /** Roadmaps con sus unidades y nodos vigentes. */
    private final RoadmapRepository roadmaps;

    /** Las mismas lecturas de reglas que usa el gate (T-18.4). */
    private final RuleReads ruleReads;

    /**
     * Problemas de la estructura del roadmap, para mostrarlos al guardar.
     *
     * @param ref roadmap que resolvió la ruta
     * @return la validación; válida si no hay problemas
     * @throws ApiException 404 si el roadmap no existe
     */
    @Transactional(readOnly = true)
    public StructureValidation validate(RoadmapRef ref) {
        RoadmapEntity roadmap = roadmaps.findById(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        Set<UUID> withoutPath = withoutPath(roadmap, Set.of());
        List<StructureProblem> problems = roadmap.getSections().stream()
                .flatMap(section -> problemsOf(section, withoutPath).stream())
                .collect(Collectors.toCollection(ArrayList::new));
        problems.addAll(roadmapProblemsOf(roadmap));
        return new StructureValidation(roadmap.getId(), problems.isEmpty(), problems);
    }

    /**
     * Problemas de todo el roadmap, sin unidad ni nodo: hoy, que no quede sin
     * ningún nodo de recuperación de vida.
     *
     * @param roadmap roadmap validado
     * @return los problemas del roadmap entero; vacía si no hay
     */
    private static List<StructureProblem> roadmapProblemsOf(RoadmapEntity roadmap) {
        // Recuperación iniciable: un nodo apagado no sirve al alumno, el que
        // quedó sin desafío tampoco y el de una unidad oculta no le llega (el
        // gate le responde 404). Esa marca la pone el Motor y no se puede
        // rechazar: este aviso es el único lugar donde queda visible.
        boolean hasRecovery = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream())
                .anyMatch(node -> node.getLivesPolicy() == LivesPolicy.RECOVERY
                        && node.isAvailable() && node.isChallengePublished() && !node.isChallengeUnavailable()
                        && node.getSection().isVisibleToStudent());
        if (hasRecovery) {
            return List.of();
        }
        // Sin recuperación, el alumno que se quede sin vidas no tendría cómo
        // recuperarlas: el aviso es del roadmap y lo nombra a él.
        return List.of(new StructureProblem(ProblemCode.MISSING_RECOVERY, null, null, roadmap.getName()));
    }

    private List<StructureProblem> problemsOf(SectionEntity section, Set<UUID> withoutPath) {
        // El inicio y el fin no se exigen: el profesor puede borrarlos (HU-64).
        List<StructureProblem> problems = new ArrayList<>();
        section.getNodes().stream()
                .filter(node -> withoutPath.contains(node.getId()))
                .map(node -> new StructureProblem(ProblemCode.NODE_WITHOUT_PATH, section.getId(), node.getId(),
                        node.getName()))
                .forEach(problems::add);
        return problems;
    }

    /**
     * Rechaza dar de baja nodos que otros nodos vigentes todavía exigen sin
     * alternativa: quedarían sin camino desde el inicio.
     *
     * @param roadmap roadmap de los nodos
     * @param removed nodos que se van a dar de baja
     * @throws ApiException 409 con los nodos que quedarían sin camino
     */
    public void requireNoNodeLosesItsPath(RoadmapEntity roadmap, Collection<UUID> removed) {
        Set<UUID> before = withoutPath(roadmap, Set.of());
        Set<UUID> after = withoutPath(roadmap, Set.copyOf(removed));
        List<String> stranded = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream())
                .filter(node -> after.contains(node.getId()) && !before.contains(node.getId()))
                .map(NodeEntity::getName)
                .toList();
        if (!stranded.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "node.leaves-without-path", String.join(", ", stranded));
        }
    }

    // Punto fijo: se suman al alcance los nodos cuya regla se cumple con lo
    // que ya es alcanzable, hasta que no entra ninguno más. El inicio y el fin
    // nunca se bloquean, así que no participan.
    private Set<UUID> withoutPath(RoadmapEntity roadmap, Set<UUID> removed) {
        List<NodeEntity> pending = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream())
                .filter(node -> !node.getType().isBoundary() && !removed.contains(node.getId()))
                .collect(Collectors.toCollection(ArrayList::new));
        Set<UUID> alive = pending.stream().map(NodeEntity::getId).collect(Collectors.toSet());
        Set<UUID> reachable = new HashSet<>();
        boolean grew = true;
        while (grew) {
            List<NodeEntity> unlocked = pending.stream()
                    .filter(node -> unlocks(node.getId(), alive, reachable))
                    .toList();
            unlocked.forEach(node -> reachable.add(node.getId()));
            pending.removeAll(unlocked);
            grew = !unlocked.isEmpty();
        }
        return pending.stream().map(NodeEntity::getId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private boolean unlocks(UUID nodeId, Set<UUID> alive, Set<UUID> reachable) {
        Optional<RuleGroup> tree = ruleReads.tree(nodeId, RuleOwnerType.NODE);
        if (tree.isPresent()) {
            return holds(tree.get().prune(alive::contains), reachable::contains);
        }
        List<UUID> required = ruleReads.nodeRequirements(nodeId);
        if (required.isEmpty()) {
            return true;
        }
        return ruleReads.nodeMode(nodeId) == PrerequisiteMode.OR
                ? required.stream().anyMatch(reachable::contains)
                : reachable.containsAll(required);
    }

    // El XP mínimo no cuenta: un alumno siempre puede llegar a juntarlo.
    private static boolean holds(RuleGroup group, Predicate<UUID> reached) {
        if (group.operands().isEmpty()) {
            return true;
        }
        Predicate<RuleNode> operandHolds = operand -> operand instanceof RuleLeaf leaf
                ? reached.test(leaf.elementId())
                : holds((RuleGroup) operand, reached);
        return group.op() == PrerequisiteMode.OR
                ? group.operands().stream().anyMatch(operandHolds)
                : group.operands().stream().allMatch(operandHolds);
    }
}
