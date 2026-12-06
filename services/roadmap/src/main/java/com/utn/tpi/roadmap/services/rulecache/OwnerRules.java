package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reglas de un nodo o una unidad vigente, como las leería la base (T-18.4).
 *
 * @param storedTree árbol guardado, o null si usa la lista plana
 * @param mode modo AND u OR de la lista plana
 * @param requirements piezas que exige la lista plana
 */
public record OwnerRules(RuleGroup storedTree, PrerequisiteMode mode, List<UUID> requirements) {

    /**
     * Copia defensiva de la lista.
     */
    public OwnerRules {
        requirements = List.copyOf(requirements);
    }

    /**
     * Árbol guardado.
     * @return el árbol, o vacío si usa la lista plana
     */
    public Optional<RuleGroup> tree() {
        return Optional.ofNullable(storedTree);
    }
}
