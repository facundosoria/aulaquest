package com.utn.tpi.roadmap.clients.auth;

import org.springframework.util.StringUtils;

/**
 * Contexto contractual de un token técnico.
 * Un token pertenece a una única combinación de audience y scope.
 * @param audience servicio destino reconocido por Gateway/Users
 * @param scope permiso acordado con ese servicio
 */
public record TechnicalTokenTarget(String audience, String scope) {

    /** Normaliza y valida la clave que separa los tokens por destino. */
    public TechnicalTokenTarget {
        audience = required(audience, "audience");
        scope = required(scope, "scope");
    }

    private static String required(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(field + " técnico no configurado");
        }
        return value.trim();
    }
}
