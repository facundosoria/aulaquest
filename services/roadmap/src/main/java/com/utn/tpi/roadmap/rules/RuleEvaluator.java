package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Único lugar que decide si un alumno cumple una regla combinada (HT-20,
 * T-20.1). Lo usan el gate y el recorrido, así el motivo que ve el alumno es
 * exactamente el que bloquea. No lee la base: recibe lo que el alumno superó
 * y su XP en un {@link RuleContext}.
 * <ul>
 *   <li>AND exige todos los operandos; OR alcanza con uno.</li>
 *   <li>El XP mínimo es una condición más del mismo grupo: se cumple solo si
 *       los operandos y el XP se cumplen.</li>
 *   <li>Un grupo sin operandos solo exige su XP; sin XP tampoco, así que se
 *       cumple (igual que un nodo sin aristas).</li>
 * </ul>
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
@Component
public class RuleEvaluator {

    /**
     * Evalúa la regla para el alumno del contexto.
     * @param rule regla a evaluar; una hoja o un grupo
     * @param context lo que el alumno superó y su XP
     * @return si se cumple y, si no, qué le falta
     */
    public RuleResult evaluate(RuleNode rule, RuleContext context) {
        if (rule instanceof RuleLeaf leaf) {
            return passed(leaf, context)
                    ? RuleResult.MET
                    : RuleResult.unmet(new RuleGap(PrerequisiteMode.AND, 0L, List.of(leaf.elementId()), List.of()));
        }
        return evaluateGroup((RuleGroup) rule, context);
    }

    /**
     * Atajo para quien solo necesita el sí o el no.
     * @param rule regla a evaluar
     * @param context lo que el alumno superó y su XP
     * @return true si el alumno cumple la regla
     */
    public boolean isSatisfied(RuleNode rule, RuleContext context) {
        return evaluate(rule, context).satisfied();
    }

    private boolean passed(RuleLeaf leaf, RuleContext context) {
        RuleElementType type = leaf.effectiveElementType(context.ownerType());
        return type == RuleElementType.SECTION
                ? context.passedSections().test(leaf.elementId())
                : context.passedNodes().test(leaf.elementId());
    }

    private RuleResult evaluateGroup(RuleGroup group, RuleContext context) {
        List<UUID> unmetLeaves = new ArrayList<>();
        List<RuleGap> unmetGroups = new ArrayList<>();
        int met = 0;
        for (RuleNode operand : group.operands()) {
            RuleResult result = evaluate(operand, context);
            if (result.satisfied()) {
                met++;
            } else if (operand instanceof RuleLeaf leaf) {
                unmetLeaves.add(leaf.elementId());
            } else {
                unmetGroups.add(result.gap());
            }
        }
        boolean operandsMet = group.operands().isEmpty()
                || (group.op() == PrerequisiteMode.OR ? met > 0 : met == group.operands().size());
        long missingXp = group.minXp() == null ? 0L : Math.max(0L, group.minXp() - context.xp());
        if (operandsMet && missingXp == 0L) {
            return RuleResult.MET;
        }
        return RuleResult.unmet(operandsMet
                ? new RuleGap(group.op(), missingXp, List.of(), List.of())
                : new RuleGap(group.op(), missingXp, unmetLeaves, unmetGroups));
    }
}
