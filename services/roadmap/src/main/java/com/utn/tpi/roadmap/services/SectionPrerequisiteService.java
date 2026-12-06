package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleContext;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleEvaluator;
import com.utn.tpi.roadmap.rules.RuleGap;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Único lugar que decide si se cumplen los requisitos de unidad. AND exige
 * todas completas, OR una. Completar una unidad es superar sus nodos
 * obligatorios (contenido leído, resto completado); sin obligatorios está
 * completa. Un requisito a una unidad dada de baja u oculta se ignora: el
 * alumno no la recibe (T-36.3), así que no podría completarla nunca.
 */
@Service
@RequiredArgsConstructor
public class SectionPrerequisiteService {

    /** Unidades vigentes, para leer el modo de cada una. */
    private final SectionRepository sections;

    /** Nodos superados por estudiante. */
    private final CompletedNodeRepository completedNodes;

    /** Lecturas de contenido registradas. */
    private final ContentReadingRepository contentReadings;

    /** Nodos vigentes, para las hojas de nodo de una regla mixta. */
    private final NodeRepository nodes;

    /** Árboles, requisitos planos y unidades vigentes, con caché en lectura (T-18.4). */
    private final RuleReads ruleReads;

    /** Único lugar que decide si un alumno cumple una regla combinada. */
    private final RuleEvaluator evaluator;

    /** XP del alumno para el XP mínimo de las reglas (HU-58, T-58.1). */
    private final RuleXpService ruleXp;

    /**
     * Indica si el estudiante cumple los requisitos de unidad de la sección.
     * @param sectionId unidad consultada
     * @param studentId estudiante
     * @return true si puede entrar a la unidad
     */
    @Transactional(readOnly = true)
    public boolean isSatisfied(UUID sectionId, UUID studentId) {
        return gapOf(sectionId, studentId).isEmpty();
    }

    /**
     * Lo que le falta al estudiante para entrar a la unidad. Quien ya superó
     * un nodo de la unidad sigue adentro; una unidad de baja u oculta no falta.
     * @param sectionId unidad consultada
     * @param studentId estudiante
     * @return lo que falta, o vacío si puede entrar a la unidad
     */
    @Transactional(readOnly = true)
    public Optional<RuleGap> gapOf(UUID sectionId, UUID studentId) {
        // Quien ya superó un nodo de la unidad ya estaba adentro. No cuenta
        // aquí un nodo cuya única puerta fue la excepción cross-unit: ese
        // acceso puntual no debe abrir la unidad para sus hermanos.
        if (completedNodes.existsByStudentIdAndSectionIdAndEnteredViaCrossUnitExceptionFalse(studentId, sectionId)) {
            return Optional.empty();
        }
        // Una zona está dentro de su unidad (T-58.2): primero hay que poder
        // entrar al padre, y lo que le falte al padre es lo que falta.
        Optional<RuleGap> parentGap = ruleReads.parentOf(sectionId).flatMap(parent -> gapOf(parent, studentId));
        if (parentGap.isPresent()) {
            return parentGap;
        }
        // Una unidad dada de baja u oculta se ignora, también en un grupo.
        RuleGroup alive = ruleReads.tree(sectionId, RuleOwnerType.SECTION)
                .map(this::aliveOnly)
                .orElseGet(() -> flatRule(sectionId));
        long xp = alive.requiresXp()
                ? sections.findById(sectionId).map(section -> ruleXp.xpOf(section.getRoadmap(), studentId)).orElse(0L)
                : 0L;
        RuleContext context = new RuleContext(nodeId -> isNodePassed(nodeId, studentId),
                id -> isComplete(id, studentId), xp, RuleElementType.SECTION);
        return Optional.ofNullable(evaluator.evaluate(alive, context).gap());
    }

    /**
     * La regla sin las hojas de nodos dados de baja ni de unidades ocultas o
     * dadas de baja.
     * @param tree regla de la unidad
     * @return la regla con solo las hojas vigentes
     */
    private RuleGroup aliveOnly(RuleGroup tree) {
        Set<UUID> aliveNodes = ruleReads.activeNodes(tree.leavesOf(RuleElementType.NODE, RuleElementType.SECTION));
        return tree.prune(RuleElementType.SECTION, aliveNodes::contains, ruleReads::countsAsRequirement);
    }

    /**
     * Requisitos planos de la unidad, sin árbol guardado, como un grupo con su modo.
     * @param sectionId unidad consultada
     * @return el grupo con las unidades exigidas que siguen vigentes
     */
    private RuleGroup flatRule(UUID sectionId) {
        List<UUID> required = ruleReads.sectionRequirements(sectionId).stream()
                .filter(ruleReads::countsAsRequirement)
                .toList();
        return RuleGroup.ofLegacy(ruleReads.sectionMode(sectionId), required, RuleElementType.SECTION);
    }

    /**
     * Indica si el estudiante completó la unidad: todos sus nodos
     * obligatorios superados (contenido = leído, resto = completado), también
     * los de sus subsecciones visibles a cualquier profundidad (T-58.2).
     * @param sectionId unidad consultada
     * @param studentId estudiante
     * @return true si la unidad está completa
     */
    @Transactional(readOnly = true)
    public boolean isComplete(UUID sectionId, UUID studentId) {
        // Sin las zonas, un padre sin nodos propios contaría como completo y
        // abriría lo que depende de él. Una zona oculta no falta (T-36.3), y
        // tampoco las que tiene adentro.
        return sections.findWithNodesById(sectionId)
                .map(section -> treePassed(section, studentId))
                .orElse(true);
    }

    private boolean treePassed(SectionEntity section, UUID studentId) {
        return mandatoryPassed(section, studentId)
                && section.getSubsections().stream()
                        .filter(SectionEntity::isVisible)
                        .allMatch(zone -> treePassed(zone, studentId));
    }

    private boolean mandatoryPassed(SectionEntity section, UUID studentId) {
        return section.getNodes().stream()
                // Una recuperación es una vía de regreso cuando faltan vidas, no una meta
                // académica que pueda impedir completar esta unidad o las que dependen de ella.
                .filter(CompletionCountability::isUnitCompletionRequirement)
                .allMatch(node -> isPassed(node, studentId));
    }

    private boolean isPassed(NodeEntity node, UUID studentId) {
        if (node.getType() == NodeType.CONTENT) {
            return contentReadings.findByStudentIdAndNodeId(studentId, node.getId()).isPresent();
        }
        return completedNodes.existsByStudentIdAndNodeId(studentId, node.getId());
    }

    /**
     * Indica si el alumno superó el nodo indicado, con la misma regla que usa
     * el cierre de una unidad (contenido leído, resto completado).
     * @param nodeId nodo exigido por una hoja
     * @param studentId alumno evaluado
     * @return true si lo superó
     */
    private boolean isNodePassed(UUID nodeId, UUID studentId) {
        return nodes.findById(nodeId).map(node -> isPassed(node, studentId)).orElse(false);
    }
}
