package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * HU48 - Detecta un objeto JSON que trae la misma clave dos veces: una en camelCase y otra en
 * snake_case ({@code optionIds} y {@code option_ids}, {@code correctIndex} y {@code correct_index}).
 *
 * <p>La normalizacion a snake_case no debe sobrescribir un valor con otra grafia de la
 * misma clave. Se rechaza el choque antes de normalizar, validar y guardar, para que la
 * clasificacion de la edicion (CI-67) compare exactamente lo que se valido.</p>
 */
public final class KeyCollisions {

    private KeyCollisions() {
    }

    /**
     * Si algun objeto del arbol tiene dos claves que se normalizan a la misma.
     *
     * @param node el payload o el criterion tal como llego, puede ser {@code null}
     * @return {@code true} si hay al menos un choque
     */
    public static boolean present(final JsonNode node) {
        if (node == null) {
            return false;
        }
        if (node.isObject()) {
            final Set<String> normalized = new HashSet<>();
            for (final Map.Entry<String, JsonNode> entry : node.properties()) {
                if (!normalized.add(ItemPayloadNormalizer.camelToSnake(entry.getKey())) || present(entry.getValue())) {
                    return true;
                }
            }
            return false;
        }
        for (final JsonNode element : node) {
            if (present(element)) {
                return true;
            }
        }
        return false;
    }
}
