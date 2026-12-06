package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.util.List;
import java.util.UUID;

/**
 * Lo que le falta al alumno en un grupo que no se cumple (HU-59 CA4): sirve
 * para decir «te falta: 2 o 4» o «te faltan 200 XP». Solo trae lo que no se
 * cumple, no el árbol entero.
 * @param op operador del grupo, para decir «y» u «o»
 * @param missingXp XP que le falta para llegar al mínimo del grupo; 0 si no hay mínimo o ya lo tiene
 * @param missingElements hojas del grupo que no superó
 * @param missingGroups grupos hijos que no se cumplen
 */
@SuppressWarnings("PMD.CommentSize")
public record RuleGap(PrerequisiteMode op, long missingXp, List<UUID> missingElements, List<RuleGap> missingGroups) {

    /**
     * Crea el hueco con copias inmutables.
     * @param op operador del grupo
     * @param missingXp XP faltante, no negativo
     * @param missingElements hojas no superadas
     * @param missingGroups grupos hijos no cumplidos
     */
    public RuleGap {
        missingElements = List.copyOf(missingElements);
        missingGroups = List.copyOf(missingGroups);
    }

    /**
     * Indica si lo que falta es solo XP.
     * @return true si no falta ningún elemento ni grupo
     */
    public boolean onlyXp() {
        return missingElements.isEmpty() && missingGroups.isEmpty();
    }
}
