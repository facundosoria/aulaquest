package com.utn.tpi.roadmap.e2e;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Utilidades JSON del harness E2E. Usa Jackson 3 ({@code tools.jackson}),
 * el mismo del servicio, para no arrastrar otro mapeador a los tests.
 */
final class E2EJson {

    /** Mapeador compartido; inmutable y thread-safe. */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private E2EJson() {
    }

    /**
     * @param body texto JSON del wire; puede venir vacío
     * @return el árbol parseado, u objeto vacío si el body está vacío
     */
    static JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return MAPPER.createObjectNode();
        }
        return MAPPER.readTree(body);
    }

    /**
     * @param value objeto serializable (mapas, listas, escalares)
     * @return su representación JSON
     */
    static String stringify(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    /**
     * Desenvuelve el envelope de plataforma {@code {data, success, ...}}. Si la
     * respuesta no viene envuelta (por ejemplo Users), devuelve el nodo raíz.
     * @param root nodo raíz de la respuesta
     * @return el cuerpo real de la respuesta
     */
    static JsonNode data(JsonNode root) {
        if (root != null && root.isObject() && root.has("data")) {
            return root.path("data");
        }
        return root;
    }

    /**
     * Lee el primer campo presente y no vacío de una lista de nombres.
     * @param node nodo a inspeccionar
     * @param names nombres candidatos (permite tolerar snake_case y camelCase)
     * @return el valor de texto, o {@code null} si ninguno está presente
     */
    static String text(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.path(name);
            if (!value.isMissingNode() && !value.isNull() && !value.asText().isBlank()) {
                return value.asText();
            }
        }
        return null;
    }

    /**
     * @param node nodo a inspeccionar
     * @param name campo numérico
     * @param fallback valor por defecto si falta
     * @return el valor largo o el fallback
     */
    static long longOrDefault(JsonNode node, String name, long fallback) {
        JsonNode value = node.path(name);
        return value.isMissingNode() || value.isNull() ? fallback : value.asLong();
    }
}
