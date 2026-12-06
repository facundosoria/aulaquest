package com.utn.tpi.roadmap.rules;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Operando hoja: un nodo o una sección que el alumno tiene que haber superado.
 * El dueño de la regla decide qué tipo de elemento es, pero desde la migración
 * V59 la hoja puede llevarlo explícito en {@code elementType}.
 * @param elementId identificador del nodo o de la sección requerida
 * @param elementType tipo del elemento; nulo en las reglas heredadas
 */
public record RuleLeaf(UUID elementId, RuleElementType elementType) implements RuleNode {

    /**
     * Crea la hoja con el tipo explícito.
     * @param elementId elemento requerido; no puede ser nulo
     * @param elementType tipo del elemento, o nulo si la regla es heredada
     */
    public RuleLeaf {
        Objects.requireNonNull(elementId, "elementId");
    }

    /**
     * Crea una hoja heredada sin tipo de elemento.
     * @param requiredElementId elemento requerido; no puede ser nulo
     */
    public RuleLeaf(UUID requiredElementId) {
        this(requiredElementId, null);
    }

    /**
     * Tipo efectivo de la hoja: el explícito o, si es heredada, el del dueño.
     * @param fallback tipo del dueño de la regla; nulo si tampoco se conoce
     * @return el tipo con el que se evalúa la hoja
     */
    public RuleElementType effectiveElementType(RuleElementType fallback) {
        if (elementType != null) {
            return elementType;
        }
        return fallback == null ? RuleElementType.NODE : fallback;
    }

    @Override
    public Set<UUID> leaves() {
        return Set.of(elementId);
    }

    @Override
    public int depth() {
        return 0;
    }
}
