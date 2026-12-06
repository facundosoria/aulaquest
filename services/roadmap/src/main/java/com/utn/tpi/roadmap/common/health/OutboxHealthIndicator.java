package com.utn.tpi.roadmap.common.health;

import com.utn.tpi.roadmap.events.outbox.OutboxMetrics;
import com.utn.tpi.roadmap.events.outbox.OutboxMetrics.OutboxSnapshot;
import com.utn.tpi.roadmap.events.outbox.OutboxProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

/**
 * Sonda de salud del Transactional Outbox.
 * Queda {@code OUT_OF_SERVICE} si Kafka está habilitado y el topic de roadmap
 * no está configurado, si hay eventos FAILED o si el pendiente más antiguo
 * supera el umbral configurado. Con Kafka deshabilitado es un no-op en {@code UP}.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class OutboxHealthIndicator implements HealthIndicator {

    /** Métricas y lectura live del outbox. */
    private final OutboxMetrics outboxMetrics;

    /** Propiedades del outbox (umbral de edad del backlog). */
    private final OutboxProperties properties;

    /** Indica si Kafka está habilitado en la aplicación. */
    private final boolean kafkaEnabled;

    /** Topic de eventos de roadmap configurado. */
    private final String roadmapTopic;

    /**
     * Constructor con inyección de dependencias.
     *
     * @param metrics métricas y lectura del outbox
     * @param outboxProperties propiedades del outbox
     * @param enabled flag de Kafka habilitado
     * @param topic topic de eventos de roadmap configurado
     */
    public OutboxHealthIndicator(
            OutboxMetrics metrics,
            OutboxProperties outboxProperties,
            @Value("${app.kafka.enabled:true}") boolean enabled,
            @Value("${app.kafka.topics.roadmap-events:}") String topic
    ) {
        this.outboxMetrics = metrics;
        this.properties = outboxProperties;
        this.kafkaEnabled = enabled;
        this.roadmapTopic = topic;
    }

    /**
     * Evalúa el estado del outbox.
     *
     * @return {@code UP} si el outbox está sano o Kafka está deshabilitado;
     *         {@code OUT_OF_SERVICE} si el topic está vacío, hay fallas o el backlog envejeció
     */
    @Override
    public Health health() {
        if (!kafkaEnabled) {
            return Health.up().withDetail("kafkaEnabled", false).build();
        }
        OutboxSnapshot snapshot = outboxMetrics.capture();
        boolean topicConfigured = roadmapTopic != null && !roadmapTopic.isBlank();
        long oldestPendingAgeSeconds = snapshot.oldestPendingAge().toSeconds();
        long thresholdSeconds = properties.pendingAgeThreshold().toSeconds();
        String reason = resolveReason(topicConfigured, snapshot.failed(), oldestPendingAgeSeconds, thresholdSeconds);
        Health.Builder builder = reason == null ? Health.up() : Health.status(Status.OUT_OF_SERVICE);
        builder.withDetail("kafkaEnabled", true)
                .withDetail("topicConfigured", topicConfigured)
                .withDetail("pending", snapshot.pending())
                .withDetail("processing", snapshot.processing())
                .withDetail("expiredProcessing", snapshot.expiredProcessing())
                .withDetail("failed", snapshot.failed())
                .withDetail("oldestPendingAgeSeconds", oldestPendingAgeSeconds)
                .withDetail("pendingAgeThresholdSeconds", thresholdSeconds);
        if (reason != null) {
            builder.withDetail("reason", reason);
        }
        return builder.build();
    }

    private String resolveReason(boolean topicConfigured, long failed, long oldestPendingAgeSeconds, long thresholdSeconds) {
        if (!topicConfigured) {
            return "roadmap-topic-not-configured";
        }
        if (failed > 0) {
            return "failed-outbox-events";
        }
        if (oldestPendingAgeSeconds > thresholdSeconds) {
            return "pending-outbox-age-exceeded";
        }
        return null;
    }
}
