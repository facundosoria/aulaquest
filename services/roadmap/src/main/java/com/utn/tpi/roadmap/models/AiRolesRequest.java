package com.utn.tpi.roadmap.models;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Asistentes de IA pedidos en el cuerpo de un nodo.
 *
 * <p>Faltar conserva lo guardado, {@code null} explícito hereda los del desafío y una lista
 * (vacía = ninguno) es un override propio (#375). Por eso el DTO lo recibe como {@link JsonNode}:
 * es la única representación que distingue el campo ausente del {@code null} explícito.</p>
 *
 * @param present si el campo vino en el cuerpo
 * @param roles asistentes pedidos, o {@code null} cuando el nodo vuelve a heredar
 */
@SuppressWarnings("PMD.CommentSize")
public record AiRolesRequest(boolean present, List<String> roles) {

    /** Cuerpo sin el campo: el nodo conserva la selección guardada. */
    public static final AiRolesRequest ABSENT = new AiRolesRequest(false, null);

    /** Cuerpo con {@code null} explícito: el nodo vuelve a heredar los del desafío. */
    public static final AiRolesRequest INHERIT = new AiRolesRequest(true, null);

    /**
     * Lee el campo del cuerpo.
     * @param body campo {@code ai_roles} tal como llegó, o {@code null} si no vino
     * @return el pedido, distinguiendo la ausencia del {@code null} explícito
     */
    public static AiRolesRequest of(JsonNode body) {
        if (body == null) {
            return ABSENT;
        }
        if (body.isNull()) {
            return INHERIT;
        }
        List<String> requested = new ArrayList<>();
        if (body.isArray()) {
            for (JsonNode item : body) {
                requested.add(item.isTextual() ? item.asText() : null);
            }
        } else {
            // Un valor que no es una lista no es un asistente: la validación responde 400.
            requested.add(null);
        }
        return new AiRolesRequest(true, requested);
    }
}
