package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;

/**
 * Normaliza las claves de un {@link JsonNode} de camelCase a snake_case canonico (HU59, #3019).
 *
 * <p>El interceptor global del front convierte las claves salientes a snake_case,
 * y esta utilidad aplica la misma forma a los pedidos de otros clientes.
 * Payload, criterion y response se guardan y se leen en snake_case; los valores
 * de las propiedades, incluidos los nombres de variables, no se modifican.</p>
 */
public final class ItemPayloadNormalizer {

    /** Caracter separador en convencion snake_case. */
    private static final char UNDERSCORE = '_';

    private ItemPayloadNormalizer() {
    }

    /**
     * Normaliza recursivamente todas las propiedades de un nodo JSON a snake_case.
     *
     * @param node el nodo a normalizar, puede ser null
     * @return el nodo normalizado con claves en snake_case
     */
    public static JsonNode normalize(final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return node;
        }
        if (node.isObject()) {
            final ObjectNode normalized = JsonNodeFactory.instance.objectNode();
            for (final Map.Entry<String, JsonNode> entry : node.properties()) {
                // Sin control de choques: KeyCollisions los rechaza antes, en el alta y en el borrador.
                normalized.set(camelToSnake(entry.getKey()), normalize(entry.getValue()));
            }
            return normalized;
        }
        if (node.isArray()) {
            final ArrayNode normalized = JsonNodeFactory.instance.arrayNode();
            for (final JsonNode element : node) {
                normalized.add(normalize(element));
            }
            return normalized;
        }
        return node;
    }

    /**
     * Convierte una clave de camelCase a snake_case, canonicalizando los separadores redundantes.
     *
     * @param key la clave original
     * @return la clave convertida a snake_case
     */
    public static String camelToSnake(final String key) {
        if (key == null) {
            return key;
        }
        final String canonical = key.replaceAll("^_+|_+$", "").replaceAll("_+", "_");
        final StringBuilder sb = new StringBuilder(canonical.length());
        for (int i = 0; i < canonical.length(); i++) {
            final char ch = canonical.charAt(i);
            if (Character.isUpperCase(ch) && i > 0 && canonical.charAt(i - 1) != UNDERSCORE
                    && (!Character.isUpperCase(canonical.charAt(i - 1))
                    || i + 1 < canonical.length() && Character.isLowerCase(canonical.charAt(i + 1)))) {
                sb.append(UNDERSCORE);
            }
            sb.append(Character.toLowerCase(ch));
        }
        return sb.toString();
    }
}
