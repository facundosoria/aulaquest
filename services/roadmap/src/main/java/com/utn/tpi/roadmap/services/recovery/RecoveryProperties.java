package com.utn.tpi.roadmap.services.recovery;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Parámetros de la recuperación automática ({@code app.recovery}).
 *
 * @param enabled si el backend crea jobs y reintenta publicaciones
 * @param autoProvisionWithoutAi si sin IA reutiliza un desafío de la sección
 * @param systemManaged si el nodo de recuperación solo lo crea el backend
 * @param maxAttempts reintentos antes de marcar {@code EXHAUSTED}
 * @param retryDelays esperas entre reintentos de publicación
 */
@ConfigurationProperties(prefix = "app.recovery")
@SuppressWarnings("PMD.CommentSize")
public record RecoveryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("true") boolean autoProvisionWithoutAi,
        @DefaultValue("true") boolean systemManaged,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("30s,2m,5m") List<Duration> retryDelays) {

    /** Espera por defecto si no hay lista configurada. */
    private static final long DEFAULT_RETRY_SECONDS = 30L;

    /**
     * Espera antes del reintento indicado.
     * @param attempt número de intento fallido, empezando en 1
     * @return la espera configurada, o la última si se acabaron
     */
    public Duration retryDelay(int attempt) {
        if (retryDelays == null || retryDelays.isEmpty()) {
            return Duration.ofSeconds(DEFAULT_RETRY_SECONDS);
        }
        int index = Math.max(0, Math.min(attempt - 1, retryDelays.size() - 1));
        return retryDelays.get(index);
    }
}
