package com.utn.tpi.roadmap.events.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Propiedades de configuración del Transactional Outbox (T-01.12.5).
 *
 * @param pollIntervalMs intervalo en milisegundos entre ejecuciones del poller
 * @param maxAttempts cantidad máxima de intentos antes de marcar el evento como FAILED
 * @param batchSize tamaño máximo del lote a bloquear y procesar en cada ciclo
 * @param sendTimeout tiempo máximo de espera por el ack de Kafka al enviar un evento
 * @param backoffBase demora base del backoff exponencial entre reintentos
 * @param backoffMax tope máximo del backoff entre reintentos
 * @param pendingAgeThreshold edad máxima del evento pendiente más antiguo antes de degradar la salud
 */
@ConfigurationProperties(prefix = "app.outbox")
@SuppressWarnings("PMD.CommentSize")
public record OutboxProperties(
        long pollIntervalMs,
        int maxAttempts,
        int batchSize,
        Duration sendTimeout,
        Duration backoffBase,
        Duration backoffMax,
        Duration pendingAgeThreshold
) {

    /** Default para intervalo de sondeo. */
    public static final long DEFAULT_POLL_INTERVAL_MS = 3000L;

    /** Default para reintentos máximos. */
    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    /** Default para tamaño de lote. */
    public static final int DEFAULT_BATCH_SIZE = 50;

    /** Default para timeout de envío. */
    public static final Duration DEFAULT_SEND_TIMEOUT = Duration.ofSeconds(10);

    /** Default para la demora base del backoff. */
    public static final Duration DEFAULT_BACKOFF_BASE = Duration.ofSeconds(3);

    /** Default para el tope del backoff. */
    public static final Duration DEFAULT_BACKOFF_MAX = Duration.ofMinutes(5);

    /** Default para la edad máxima tolerada del backlog pendiente (10 minutos). */
    public static final Duration DEFAULT_PENDING_AGE_THRESHOLD = Duration.ofMinutes(10);

    /** Constructor compacto con valores por defecto. */
    public OutboxProperties {
        if (pollIntervalMs <= 0) {
            pollIntervalMs = DEFAULT_POLL_INTERVAL_MS;
        }
        if (maxAttempts <= 0) {
            maxAttempts = DEFAULT_MAX_ATTEMPTS;
        }
        if (batchSize <= 0) {
            batchSize = DEFAULT_BATCH_SIZE;
        }
        if (sendTimeout == null) {
            sendTimeout = DEFAULT_SEND_TIMEOUT;
        }
        if (backoffBase == null || backoffBase.isNegative() || backoffBase.isZero()) {
            backoffBase = DEFAULT_BACKOFF_BASE;
        }
        if (backoffMax == null || backoffMax.isNegative() || backoffMax.isZero()) {
            backoffMax = DEFAULT_BACKOFF_MAX;
        }
        if (backoffMax.compareTo(backoffBase) < 0) {
            backoffMax = backoffBase;
        }
        if (pendingAgeThreshold == null || pendingAgeThreshold.isNegative() || pendingAgeThreshold.isZero()) {
            pendingAgeThreshold = DEFAULT_PENDING_AGE_THRESHOLD;
        }
    }
}
