package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.UnlockOrigin;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.rules.RuleContext;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleEvaluator;
import com.utn.tpi.roadmap.rules.RuleGap;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Único lugar que decide si los prerrequisitos de un nodo están cumplidos.
 * Un nodo sin aristas siempre está satisfecho. En modo AND exige todos los
 * prerrequisitos cumplidos; en modo OR alcanza con uno (D-01). Los nodos de
 * contenido se cumplen con la lectura y los demás, con un desafío superado.
 * Una regla que cambia rige para todos los alumnos; solo quien ya tiene un resultado en el nodo
 * (lo superó, lo leyó o cerró un intento) conserva el acceso para reintentar.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PrerequisiteService {

    /** Aristas de prerrequisito entre nodos. */
    private final NodePrerequisiteRepository prerequisites;

    /** Nodos, para leer el modo de cada uno. */
    private final NodeRepository nodes;

    /** Nodos superados por estudiante. */
    private final CompletedNodeRepository completedNodes;

    /** Lecturas registradas de nodos de contenido. */
    private final ContentReadingRepository contentReadings;

    /** Desbloqueos anunciados, para no repetir el evento de un nodo ya abierto. */
    private final NodeUnlockRepository nodeUnlocks;

    /** Resultados de intentos por nodo, aprobados o no. */
    private final XpMovementRepository movements;

    /** Árboles de reglas guardados (HU-59); sin árbol rige la lista plana. */
    private final RuleTreeStore ruleStore;

    /** Único lugar que decide si un alumno cumple una regla combinada. */
    private final RuleEvaluator evaluator;

    /** Requisitos de unidad, para las hojas de sección de una regla mixta. */
    private final SectionPrerequisiteService sectionPrerequisites;

    /** XP del alumno para el XP mínimo de las reglas (HU-58, T-20.2). */
    private final RuleXpService ruleXp;

    /** Lecturas de estructura de las reglas, con caché en lectura (T-18.4). */
    private final RuleReads ruleReads;

    /** Shared detector for the one-node cross-unit entry exception. */
    private final CrossUnitEntryRule crossUnitEntryRule;

    /**
     * Indica si el estudiante puede avanzar hacia el nodo: cumple la regla vigente o ya tiene un
     * resultado en él. Una regla que cambia rige para todos, pero no le quita el reintento a quien
     * ya lo intentó.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @return true si puede avanzar hacia el nodo
     */
    @Transactional(readOnly = true)
    public boolean isSatisfied(UUID nodeId, UUID studentId) {
        return gapOf(nodeId, studentId).isEmpty();
    }

    /**
     * Variante para lotes de progreso: el llamador ya sabe si el alumno tiene
     * un resultado en el nodo, así no repite tres consultas por nodo.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @param hasResult si el alumno ya tiene un resultado en el nodo
     * @return true si puede avanzar hacia el nodo
     */
    @Transactional(readOnly = true)
    public boolean isSatisfied(UUID nodeId, UUID studentId, boolean hasResult) {
        return gapOf(nodeId, studentId, hasResult).isEmpty();
    }

    /**
     * Lo que le falta al estudiante para cumplir los prerrequisitos del nodo: es la misma
     * decisión que {@link #isSatisfied}, que solo mira si hay algo que falta. Una regla plana se
     * evalúa como un grupo con su modo, y los nodos dados de baja no figuran como faltantes.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @return lo que falta, o vacío si cumple la regla vigente o ya tiene un resultado en el nodo
     */
    @Transactional(readOnly = true)
    public Optional<RuleGap> gapOf(UUID nodeId, UUID studentId) {
        if (hasResultIn(nodeId, studentId)) {
            return Optional.empty();
        }
        return ruleGapOf(nodeId, studentId);
    }

    /**
     * Variante para lotes de progreso: el llamador ya sabe si el alumno tiene
     * un resultado en el nodo.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @param hasResult si el alumno ya tiene un resultado en el nodo
     * @return lo que falta, o vacío si cumple la regla o ya tiene un resultado
     */
    @Transactional(readOnly = true)
    public Optional<RuleGap> gapOf(UUID nodeId, UUID studentId, boolean hasResult) {
        return hasResult ? Optional.empty() : ruleGapOf(nodeId, studentId);
    }

    /**
     * Hoja única de nodo de otra unidad, solo si la regla vigente del nodo no tiene
     * XP ni otros grupos u operandos y la hoja continúa activa.
     * @param nodeId nodo cuya regla se consulta
     * @return el nodo prerrequisito si la regla tiene exactamente esa forma
     */
    @Transactional(readOnly = true)
    public Optional<UUID> soleCrossUnitNodeLeaf(UUID nodeId) {
        return crossUnitEntryRule.soleCrossUnitNodeLeaf(nodeId);
    }

    /**
     * Whether the student passed this prerequisite node (completed_node), as a node leaf is evaluated.
     * @param nodeId prerequisite node
     * @param studentId student consulted
     * @return true if the student passed the node
     */
    @Transactional(readOnly = true)
    public boolean isNodeSatisfied(UUID nodeId, UUID studentId) {
        return completedNodes.existsByStudentIdAndNodeId(studentId, nodeId);
    }

    /**
     * Indica si el estudiante cumple la regla vigente del nodo, sin contar sus resultados previos.
     * Es lo que decide si un nodo se abre ahora y se anuncia como desbloqueado.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @return true si la regla vigente se cumple
     */
    private boolean meetsRule(UUID nodeId, UUID studentId) {
        return ruleGapOf(nodeId, studentId).isEmpty();
    }

    /**
     * Si el alumno ya tiene un resultado en el nodo: lo superó, lo leyó o cerró algún intento,
     * aprobado o no. Quien lo tiene sigue pudiendo reintentar aunque la regla haya cambiado.
     * @param nodeId nodo consultado
     * @param studentId estudiante
     * @return true si hay un resultado registrado
     */
    private boolean hasResultIn(UUID nodeId, UUID studentId) {
        return completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)
                || contentReadings.findByStudentIdAndNodeId(studentId, nodeId).isPresent()
                || movements.existsByStudentIdAndNodeId(studentId, nodeId);
    }

    private Optional<RuleGap> ruleGapOf(UUID nodeId, UUID studentId) {
        Optional<RuleGroup> tree = ruleReads.tree(nodeId, RuleOwnerType.NODE);
        if (tree.isPresent()) {
            return treeGap(tree.get(), nodeId, studentId);
        }
        List<UUID> required = requiredOf(nodeId);
        RuleGroup flat = RuleGroup.ofLegacy(ruleReads.nodeMode(nodeId), required, RuleElementType.NODE);
        return Optional.ofNullable(evaluator.evaluate(flat, contextFor(studentId, 0L, required)).gap());
    }

    /**
     * Evalúa qué nodos abre lo que el alumno acaba de aprobar y los registra
     * con su causa (T-03.3). Un solo nivel: desbloquear no es completar.
     * @param completedNodeId nodo recién superado
     * @param studentId estudiante del evento
     * @param eventId evento que trajo el resultado
     * @return lista de identificadores de nodos desbloqueados efectivamente por esta transacción
     */
    @Transactional
    public List<UUID> recordUnlocksAfter(UUID completedNodeId, UUID studentId, UUID eventId) {
        List<UUID> opened = prerequisites.findByPrerequisiteNodeId(completedNodeId).stream()
                .map(NodePrerequisiteEntity::getNodeId)
                .distinct()
                .filter(nodeId -> !nodeUnlocks.existsByStudentIdAndNodeId(studentId, nodeId))
                .filter(nodeId -> meetsRule(nodeId, studentId))
                .toList();
        List<UUID> inserted = opened.stream()
                .filter(nodeId -> insert(studentId, nodeId, UnlockOrigin.PROGRESS, completedNodeId, eventId))
                .toList();
        if (!inserted.isEmpty()) {
            log.debug("Evento {}: el alumno {} superó el nodo {} y desbloqueó {}",
                    eventId, studentId, completedNodeId, inserted);
        }
        return inserted;
    }

    /**
     * Registra los nodos que el alumno acaba de abrir por llegar al XP mínimo de su regla (T-20.2).
     * Toma los nodos del curso con una regla de XP que miden el XP que cambió, y registra los que ya
     * se cumplen y todavía no figuraban. Va después de sumar el XP, haya aprobado o no.
     * @param scope ámbito del XP que sumó: el curso o el roadmap propio
     * @param studentId estudiante del evento
     * @param eventId evento que trajo el resultado
     * @return identificadores de los nodos desbloqueados por esta transacción
     */
    @Transactional
    public List<UUID> recordXpUnlocks(XpScope scope, UUID studentId, UUID eventId) {
        List<UUID> candidates = ruleStore.findOwnerIdsWithMinXp(scope.courseCohortId(), RuleOwnerType.NODE);
        return nodes.findAllById(candidates).stream()
                .filter(node -> measuresScope(node.getSection().getRoadmap(), scope))
                .map(NodeEntity::getId)
                .filter(nodeId -> !nodeUnlocks.existsByStudentIdAndNodeId(studentId, nodeId))
                .filter(nodeId -> meetsRule(nodeId, studentId))
                .filter(nodeId -> insert(studentId, nodeId, UnlockOrigin.XP, null, eventId))
                .toList();
    }

    private boolean measuresScope(RoadmapEntity roadmap, XpScope scope) {
        return scope.isCourse()
                ? roadmap.getProgressScope() == ProgressScope.COURSE
                : roadmap.getId().equals(scope.ownRoadmapId());
    }

    /**
     * Escribe el desbloqueo tolerando que otra transacción se haya adelantado
     * (D-T033-03).
     * @param studentId estudiante
     * @param nodeId nodo desbloqueado
     * @param origin por qué se registra
     * @param causeNodeId nodo causante
     * @param causeEventId evento causante
     * @return true si esta transacción fue la que lo insertó
     */
    private boolean insert(UUID studentId, UUID nodeId, UnlockOrigin origin,
                           UUID causeNodeId, UUID causeEventId) {
        return nodeUnlocks.insertIfAbsent(UUID.randomUUID(), studentId, nodeId, origin.name(),
                causeNodeId, causeEventId, Instant.now()) > 0;
    }

    /**
     * Evalúa el árbol de reglas del nodo para el alumno: un nodo cuenta si el alumno lo superó.
     * El XP mínimo se mide con el XP del alumno en el roadmap del nodo (T-20.2), y solo se busca si la
     * regla lo exige.
     * <p>
     * Primero se evalúa la regla tal cual: si se cumple no hace falta mirar qué hojas siguen vivas.
     * Recién si no se cumple se podan las hojas de nodos dados de baja y se vuelve a evaluar, para
     * que un nodo borrado no deje bloqueado para siempre a quien lo exigía (igual que en secciones).
     * Lo que falta es lo de la regla podada: un nodo dado de baja no se le pide al alumno.
     * @param tree regla del nodo
     * @param nodeId nodo dueño de la regla, de donde sale el roadmap del XP
     * @param studentId estudiante
     * @return lo que falta; vacío si el alumno cumple la regla
     */
    private Optional<RuleGap> treeGap(RuleGroup tree, UUID nodeId, UUID studentId) {
        long xp = tree.requiresXp()
                ? nodes.findById(nodeId).map(node -> ruleXp.xpOf(node.getSection().getRoadmap(), studentId)).orElse(0L)
                : 0L;
        RuleContext context = contextFor(studentId, xp, tree.leavesOf(RuleElementType.NODE, RuleElementType.NODE));
        if (evaluator.isSatisfied(tree, context)) {
            return Optional.empty();
        }
        return Optional.ofNullable(evaluator.evaluate(aliveOnly(tree), context).gap());
    }

    /**
     * Contexto del evaluador: las hojas de nodo miran lo superado y las de
     * sección, si la unidad está completa. El dueño de la regla es un nodo, así
     * que una hoja heredada sin tipo se evalúa como nodo.
     * @param studentId estudiante evaluado
     * @param xp XP del alumno
     * @param nodeIds identificadores actuales para resolver el tipo de cada hoja
     * @return el contexto de la regla del nodo
     */
    private RuleContext contextFor(UUID studentId, long xp, Collection<UUID> nodeIds) {
        Map<UUID, NodeType> types = nodes.findAllById(nodeIds).stream()
                .collect(Collectors.toMap(NodeEntity::getId, NodeEntity::getType));
        return new RuleContext(
                id -> isCompleted(id, studentId, types.get(id)),
                id -> sectionPrerequisites.isComplete(id, studentId),
                xp, RuleElementType.NODE);
    }

    /**
     * La regla sin las hojas que apuntan a un nodo dado de baja o a una unidad
     * oculta o dada de baja.
     * @param tree regla del nodo
     * @return la regla con solo las hojas vigentes
     */
    private RuleGroup aliveOnly(RuleGroup tree) {
        Set<UUID> aliveNodes = ruleReads.activeNodes(tree.leavesOf(RuleElementType.NODE, RuleElementType.NODE));
        return tree.prune(RuleElementType.NODE, aliveNodes::contains, ruleReads::countsAsRequirement);
    }

    private List<UUID> requiredOf(UUID nodeId) {
        return ruleReads.nodeRequirements(nodeId);
    }

    private boolean isCompleted(UUID nodeId, UUID studentId, NodeType nodeType) {
        if (nodeType == NodeType.CONTENT) {
            return contentReadings.findByStudentIdAndNodeId(studentId, nodeId).isPresent();
        }
        if (nodeType != null) {
            return completedNodes.existsByStudentIdAndNodeId(studentId, nodeId);
        }
        // Un nodo dado de baja no tiene un tipo vigente. Se conserva su historial al evaluar
        // reglas anteriores a que se eliminara.
        return completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)
                || contentReadings.findByStudentIdAndNodeId(studentId, nodeId).isPresent();
    }
}
