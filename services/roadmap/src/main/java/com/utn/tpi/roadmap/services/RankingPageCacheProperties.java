package com.utn.tpi.roadmap.services;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración de la caché corta de la vista completa del profesor que usan
 * los pedidos paginados del ranking. Evita rearmar el ranking entero en cada
 * página o tecla de búsqueda; con TTL cero queda apagada.
 *
 * @param ttl antigüedad máxima de los datos de una página; cero apaga la caché
 * @param maxSize cantidad máxima de vistas completas en memoria
 */
@Validated
@ConfigurationProperties(prefix = "app.ranking.page-cache")
public record RankingPageCacheProperties(
        @NotNull @DefaultValue("10s") Duration ttl,
        @Positive @DefaultValue("200") int maxSize) {

    /**
     * Rechaza un TTL negativo al arrancar.
     * @throws IllegalArgumentException si {@code ttl} es negativo
     */
    public RankingPageCacheProperties {
        if (ttl != null && ttl.isNegative()) {
            throw new IllegalArgumentException("app.ranking.page-cache.ttl no puede ser negativo: " + ttl);
        }
    }

    /**
     * Indica si la caché está encendida.
     * @return false cuando el TTL es cero
     */
    public boolean enabled() {
        return !ttl.isZero();
    }
}
