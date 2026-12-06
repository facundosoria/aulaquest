package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.parameters.ParameterCatalog;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuración de las reglas de desbloqueo (HU-58 y HU-59). Los límites salen de
 * configuración externa: no son constantes del código (RF-NFR-01).
 *
 * @param maxDepth niveles de grupos anidados que se aceptan; más allá no hay UI que los pueda mostrar
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.rules")
public record RuleProperties(@DefaultValue(ParameterCatalog.DEFAULT_DEPTH_TEXT) int maxDepth) {

    /** Mínimo de niveles que permite armar un grupo. */
    private static final int MIN_DEPTH = 1;

    /**
     * Crea la configuración y rechaza un tope que no deja armar ni un grupo.
     * @param maxDepth niveles de grupos anidados; al menos 1
     */
    public RuleProperties {
        if (maxDepth < MIN_DEPTH) {
            throw new IllegalArgumentException("app.rules.max-depth debe ser al menos " + MIN_DEPTH);
        }
    }
}
