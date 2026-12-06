package com.utn.tpi.roadmap.clients.inventory;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway; nunca la del micro de Accounting
 * @param livesAvailabilityPath path liviano §3.1 del Gate: solo devuelve
 *        {@code current_lives} y {@code reserved_lives}, sin depender de la
 *        habilitación de consultas de inventario de Accounting
 * @param equipSummaryPath path del resumen de vidas, saldo e ítems (acta v1 §3.7),
 *        que alimenta la pantalla de inventario
 * @param timeout espera máxima de conexión y de lectura de cada llamada
 * @param cacheTtl vigencia de una respuesta (Gate e inventario)
 * @param maxCacheSize máximo de pares curso/alumno cacheados
 * @param lastKnownRetention cuánto se conserva el último inventario conocido
 *        para mostrarlo desactualizado si Accounting cae (acta v1 §6.2, T-35.1)
 * @param tokenAudience audience de Accounting acordada externamente; sin default contractual
 * @param tokenScope scope de lectura acordado externamente; sin default contractual
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.inventory")
public record InventoryProperties(
        @NotBlank String baseUrl,
        @NotBlank String livesAvailabilityPath,
        @NotBlank String equipSummaryPath,
        @NotNull Duration timeout,
        @NotNull Duration cacheTtl,
        @Positive int maxCacheSize,
        @NotNull Duration lastKnownRetention,
        String tokenAudience,
        String tokenScope) {

    /**
     * Un timeout {@code 0} o negativo lo interpreta la fábrica HTTP como "sin
     * límite": exactamente lo que este cliente quiere evitar. Se rechaza al
     * arrancar en vez de aceptarlo en silencio.
     */
    public InventoryProperties {
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("app.clients.inventory.timeout debe ser mayor a 0");
        }
    }
}
