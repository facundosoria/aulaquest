package com.utn.tpi.roadmap.services;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración de la caché de respaldo en memoria para el ranking (T-45.7).
 * Se pierde al reiniciar la aplicación por ser puramente en memoria.
 *
 * @param ttl tiempo de retención del último ranking exitoso
 * @param maxSize cantidad máxima de vistas almacenadas en memoria
 */
@Validated
@ConfigurationProperties(prefix = "app.ranking.fallback-cache")
public record RankingFallbackCacheProperties(
        @NotNull @DefaultValue("24h") Duration ttl,
        @Positive @DefaultValue("1000") int maxSize) {
}
