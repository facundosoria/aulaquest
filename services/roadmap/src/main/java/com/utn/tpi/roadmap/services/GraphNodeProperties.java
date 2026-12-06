package com.utn.tpi.roadmap.services;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Tope de reintentos configurables de un nodo (HU-41 CA2, T-32.4).
 * Lo informa el entorno: sin {@code NODE_MAX_RETRIES} no hay tope superior y
 * el nodo solo queda acotado por el mínimo del DTO.
 *
 * @param maxRetries tope de reintentos, o null si no se configuró
 */
@Validated
@ConfigurationProperties(prefix = "app.graph.node")
public record GraphNodeProperties(@Min(0) Integer maxRetries) {
}
