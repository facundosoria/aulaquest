package com.utn.tpi.roadmap.events.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.UUID;

/**
 * Propiedades de la entrega en dos fases del Transactional Outbox.
 * El reclamo usa un lock con vencimiento para recuperar eventos PROCESSING
 * cuando una instancia cae antes de marcar el resultado.
 *
 * @param lockDuration vigencia del lock de reclamo; al vencer, otra instancia recupera el evento
 * @param dltTopic topic dead-letter para los eventos que agotan los reintentos
 * @param claimBatchSize tamaño del lote de reclamo; 0 usa {@code app.outbox.batch-size}
 * @param instanceId identificador de la instancia que firma el lock; vacío genera uno por proceso
 */
@ConfigurationProperties(prefix = "app.outbox")
@SuppressWarnings("PMD.CommentSize")
public record OutboxDeliveryProperties(
        Duration lockDuration,
        String dltTopic,
        int claimBatchSize,
        String instanceId
) {

    /** Default para la vigencia del lock de reclamo. */
    public static final Duration DEFAULT_LOCK_DURATION = Duration.ofSeconds(30);

    /** Default para la DLT propia del dominio (contratos-kafka v3, §8). */
    public static final String DEFAULT_DLT_TOPIC = "roadmap.events.DLT";

    /** Valor que indica usar el batch-size general. */
    public static final int USE_DEFAULT_BATCH_SIZE = 0;

    /** Longitud del sufijo aleatorio del identificador de instancia generado. */
    private static final int INSTANCE_SUFFIX_LENGTH = 8;

    /** Constructor compacto con valores por defecto. */
    public OutboxDeliveryProperties {
        if (lockDuration == null || lockDuration.isNegative() || lockDuration.isZero()) {
            lockDuration = DEFAULT_LOCK_DURATION;
        }
        if (dltTopic == null || dltTopic.isBlank()) {
            dltTopic = DEFAULT_DLT_TOPIC;
        }
        if (claimBatchSize < 0) {
            claimBatchSize = USE_DEFAULT_BATCH_SIZE;
        }
        if (instanceId == null || instanceId.isBlank()) {
            instanceId = "roadmap-service-" + UUID.randomUUID().toString().substring(0, INSTANCE_SUFFIX_LENGTH);
        }
    }
}
