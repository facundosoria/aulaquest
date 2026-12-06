package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.RankingScoreSource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Fuente de la nota del ranking por notas (T-45.11) y caché de las notas del
 * Motor. Un valor de fuente inválido o una caché mal configurada frenan el arranque.
 * @param scoreSource LOCAL (por defecto) o MOTOR
 * @param motorScores caché de las notas leídas del Motor
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.ranking")
public record RankingScoreProperties(
        @NotNull @DefaultValue("LOCAL") RankingScoreSource scoreSource,
        @Valid @NotNull @DefaultValue MotorScoresCache motorScores) {

    /**
     * Caché corta de las notas por organización, ámbito y alcance: las vistas
     * del alumno no se cachean, y sin esto cada alumno que abre el ranking
     * dispara la misma consulta de todo el curso. Guarda también las fallas,
     * así un Motor caído no recibe una llamada por pedido. Pasado {@code ttl}
     * se sigue sirviendo la nota anterior mientras se recarga en segundo
     * plano, hasta {@code maxStale}; recién ahí un pedido espera al Motor.
     * @param ttl edad a partir de la cual se recarga; cero apaga la caché
     * @param maxStale edad máxima de lo que se sirve; no menor que {@code ttl}
     * @param maxSize cantidad máxima de entradas
     */
    public record MotorScoresCache(
            @NotNull @DefaultValue("10s") Duration ttl,
            @NotNull @DefaultValue("60s") Duration maxStale,
            @Positive @DefaultValue("200") int maxSize) {

        /**
         * Rechaza un TTL negativo o una edad máxima menor que el TTL.
         * @throws IllegalArgumentException si la configuración es inválida
         */
        public MotorScoresCache {
            if (ttl != null && ttl.isNegative()) {
                throw new IllegalArgumentException("app.ranking.motor-scores.ttl no puede ser negativo: " + ttl);
            }
            if (ttl != null && maxStale != null && maxStale.compareTo(ttl) < 0) {
                throw new IllegalArgumentException("app.ranking.motor-scores.max-stale (" + maxStale
                        + ") no puede ser menor que ttl (" + ttl + ")");
            }
        }
    }
}
