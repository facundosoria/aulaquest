package com.utn.tpi.roadmap.services;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Parámetros de la cola de sincronización de unidades ({@code app.sync.jobs}).
 *
 * @param enabled si el worker procesa la cola
 * @param pollMs cada cuánto busca jobs listos
 * @param initialDelayMs espera inicial del planificador
 * @param batchSize jobs que reclama por pasada
 * @param maxAttempts intentos máximos antes de marcar {@code FAILED}
 * @param lease duración del lease de un worker
 * @param workers hilos del ejecutor de sincronizaciones
 * @param retentionDone retención de jobs terminados bien
 * @param retentionFailed retención de jobs fallidos
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.sync.jobs")
public record SyncJobProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("2000") @Min(1) long pollMs,
        @DefaultValue("5000") @Min(0) long initialDelayMs,
        @DefaultValue("5") @Min(1) int batchSize,
        @DefaultValue("5") @Min(1) int maxAttempts,
        @NotNull @DefaultValue("2m") Duration lease,
        @DefaultValue("2") @Min(1) int workers,
        @NotNull @DefaultValue("7d") Duration retentionDone,
        @NotNull @DefaultValue("30d") Duration retentionFailed) {

    /**
     * Rechaza duraciones inválidas al arrancar.
     *
     * @throws IllegalArgumentException si el lease o el latido no son positivos
     */
    public SyncJobProperties {
        if (lease != null && (lease.isZero() || lease.isNegative())) {
            throw new IllegalArgumentException("app.sync.jobs.lease debe ser positiva");
        }
        if (retentionDone != null && (retentionDone.isZero() || retentionDone.isNegative())) {
            throw new IllegalArgumentException("app.sync.jobs.retention-done debe ser positiva");
        }
        if (retentionFailed != null && (retentionFailed.isZero() || retentionFailed.isNegative())) {
            throw new IllegalArgumentException("app.sync.jobs.retention-failed debe ser positiva");
        }
    }
}
