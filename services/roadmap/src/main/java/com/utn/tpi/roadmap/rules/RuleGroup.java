package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Grupo de una regla: un operador AND u OR sobre sus operandos, con un XP
 * mínimo opcional (HU-58 y HU-59). Los operandos son hojas u otros grupos, así
 * que {@code A y (B o C)} es un AND con una hoja y un OR.
 * <p>
 * Un grupo sin operandos y con {@code minXp} solo exige XP. Un grupo sin
 * operandos ni {@code minXp} no exige nada y el validador lo rechaza al guardar.
 * @param op cómo se combinan los operandos; si es nulo se toma AND, como hoy
 * @param minXp XP mínimo del alumno, mayor o igual a 0; nulo si no hay mínimo
 * @param operands hojas y grupos hijos, en el orden en que se guardaron
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record RuleGroup(PrerequisiteMode op, Long minXp, List<RuleNode> operands) implements RuleNode {

    /**
     * Crea el grupo con una copia inmutable de los operandos.
     * @param op operador, o nulo para AND
     * @param minXp XP mínimo, o nulo
     * @param operands operandos; no puede ser nulo ni traer elementos nulos
     */
    public RuleGroup {
        op = op == null ? PrerequisiteMode.AND : op;
        operands = List.copyOf(Objects.requireNonNull(operands, "operands"));
    }

    /**
     * Grupo AND sin XP mínimo.
     * @param operands operandos del grupo
     * @return el grupo
     */
    public static RuleGroup and(RuleNode... operands) {
        return new RuleGroup(PrerequisiteMode.AND, null, Arrays.asList(operands));
    }

    /**
     * Grupo OR sin XP mínimo.
     * @param operands operandos del grupo
     * @return el grupo
     */
    public static RuleGroup or(RuleNode... operands) {
        return new RuleGroup(PrerequisiteMode.OR, null, Arrays.asList(operands));
    }

    /**
     * Hoja para un elemento, para armar árboles con menos ruido.
     * @param elementId nodo o sección requerida
     * @return la hoja
     */
    public static RuleLeaf leaf(UUID elementId) {
        return new RuleLeaf(elementId);
    }

    /**
     * Pasa las reglas de hoy (un modo y una lista plana) a un árbol de un solo
     * grupo, que es lo que dice el modelo que son (T-16.4): no pierde nada.
     * @param mode modo del nodo o de la sección; nulo se toma como AND
     * @param prerequisiteIds prerrequisitos vigentes
     * @return el grupo equivalente
     */
    public static RuleGroup ofLegacy(PrerequisiteMode mode, Collection<UUID> prerequisiteIds) {
        return ofLegacy(mode, prerequisiteIds, null);
    }

    /**
     * Pasa las reglas de hoy a un árbol de un solo grupo informando el tipo de
     * cada hoja. Es la variante que usan las reglas nuevas, que ya saben si el
     * prerrequisito es un nodo o una sección.
     * @param mode modo del nodo o de la sección; nulo se toma como AND
     * @param prerequisiteIds prerrequisitos vigentes
     * @param elementType tipo de los elementos; nulo conserva las hojas heredadas
     * @return el grupo equivalente
     */
    public static RuleGroup ofLegacy(PrerequisiteMode mode, Collection<UUID> prerequisiteIds,
                                     RuleElementType elementType) {
        List<RuleNode> leaves = new LinkedHashSet<>(prerequisiteIds).stream()
                .<RuleNode>map(id -> new RuleLeaf(id, elementType))
                .toList();
        return new RuleGroup(mode, null, leaves);
    }

    /**
     * Copia del grupo con otro XP mínimo.
     * @param xp nuevo mínimo, o nulo para quitarlo
     * @return el grupo nuevo
     */
    public RuleGroup withMinXp(Long xp) {
        return new RuleGroup(op, xp, operands);
    }

    /**
     * Indica si el grupo no exige nada: sin operandos y sin XP mínimo.
     * @return true si es un grupo vacío
     */
    public boolean isEmpty() {
        return operands.isEmpty() && minXp == null;
    }

    /**
     * Indica si el grupo o alguno de sus descendientes exige XP mínimo. Sirve para no buscar el XP del
     * alumno cuando la regla no lo necesita.
     * @return true si algún grupo del árbol tiene {@code minXp}
     */
    public boolean requiresXp() {
        return minXp != null || operands.stream()
                .anyMatch(operand -> operand instanceof RuleGroup child && child.requiresXp());
    }

    /**
     * Copia de la regla sin las hojas que ya no rigen, por ejemplo las que apuntan a una
     * sección dada de baja. Un grupo hijo que se queda sin nada que exigir se descarta; el
     * raíz se conserva aunque quede vacío, y un grupo vacío se cumple.
     * @param keep dice si una hoja sigue vigente
     * @return la regla sin las hojas caídas
     */
    public RuleGroup prune(Predicate<UUID> keep) {
        List<RuleNode> kept = new ArrayList<>();
        for (RuleNode operand : operands) {
            if (operand instanceof RuleLeaf leaf) {
                if (keep.test(leaf.elementId())) {
                    kept.add(leaf);
                }
            } else {
                RuleGroup child = ((RuleGroup) operand).prune(keep);
                if (!child.isEmpty()) {
                    kept.add(child);
                }
            }
        }
        return new RuleGroup(op, minXp, kept);
    }

    /**
     * Hojas de la regla con su tipo resuelto, en el orden en que aparecen.
     * @param fallback tipo del dueño para las hojas heredadas
     * @return las hojas, con el tipo del dueño cuando no lo traen
     */
    public List<RuleLeaf> leafNodes(RuleElementType fallback) {
        List<RuleLeaf> found = new ArrayList<>();
        for (RuleNode operand : operands) {
            if (operand instanceof RuleLeaf leaf) {
                found.add(leaf.elementType() == null
                        ? new RuleLeaf(leaf.elementId(), leaf.effectiveElementType(fallback))
                        : leaf);
            } else {
                found.addAll(((RuleGroup) operand).leafNodes(fallback));
            }
        }
        return found;
    }

    /**
     * Hojas del tipo pedido, resolviendo las heredadas con el tipo del dueño.
     * @param type tipo de hoja buscado
     * @param fallback tipo del dueño de la regla para las hojas sin tipo
     * @return identificadores de las hojas de ese tipo, sin repetir
     */
    public Set<UUID> leavesOf(RuleElementType type, RuleElementType fallback) {
        Set<UUID> found = new LinkedHashSet<>();
        for (RuleNode operand : operands) {
            if (operand instanceof RuleLeaf leaf) {
                if (leaf.effectiveElementType(fallback) == type) {
                    found.add(leaf.elementId());
                }
            } else {
                found.addAll(((RuleGroup) operand).leavesOf(type, fallback));
            }
        }
        return found;
    }

    /**
     * Copia de la regla sin las hojas que ya no rigen, distinguiendo nodos de
     * secciones. Una hoja heredada usa el tipo del dueño de la regla.
     * @param fallback tipo del dueño para las hojas sin tipo
     * @param keepNodes dice si una hoja de nodo sigue vigente
     * @param keepSections dice si una hoja de sección sigue vigente
     * @return la regla sin las hojas caídas
     */
    public RuleGroup prune(RuleElementType fallback, Predicate<UUID> keepNodes,
                           Predicate<UUID> keepSections) {
        List<RuleNode> kept = new ArrayList<>();
        for (RuleNode operand : operands) {
            if (operand instanceof RuleLeaf leaf) {
                Predicate<UUID> keep = leaf.effectiveElementType(fallback) == RuleElementType.SECTION
                        ? keepSections : keepNodes;
                if (keep.test(leaf.elementId())) {
                    kept.add(leaf);
                }
            } else {
                RuleGroup child = ((RuleGroup) operand).prune(fallback, keepNodes, keepSections);
                if (!child.isEmpty()) {
                    kept.add(child);
                }
            }
        }
        return new RuleGroup(op, minXp, kept);
    }

    @Override
    public Set<UUID> leaves() {
        Set<UUID> all = new LinkedHashSet<>();
        operands.forEach(operand -> all.addAll(operand.leaves()));
        return all;
    }

    @Override
    public int depth() {
        return 1 + operands.stream().mapToInt(RuleNode::depth).max().orElse(0);
    }
}
