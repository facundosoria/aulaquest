package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.CorrelationContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Componente programado que entrega los eventos del outbox en dos fases:
 * reclama el lote con un lock corto, publica cada evento fuera de transacción
 * y persiste el resultado por evento. Los agotados se derivan a la DLT.
 */
@Component
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class OutboxPoller {

    /** Template de Kafka autoconfigurado. */
    private final KafkaTemplate<Object, Object> kafkaTemplate;

    /** Transacciones cortas de reclamo y marcado. */
    private final OutboxClaimService claimService;

    /** JDBC lookup that enumerates tenants without opening a tenant-scoped Hibernate session. */
    private final OutboxOrganizations organizations;

    /** Propiedades de configuración del outbox. */
    private final OutboxProperties properties;

    /** Propiedades del reclamo y de la DLT. */
    private final OutboxDeliveryProperties deliveryProperties;

    /** Métricas de DLT del outbox. */
    private final OutboxMetrics metrics;

    /** Topic destino configurado para los eventos de roadmap. */
    private final String topic;

    /** Indicador para emitir la advertencia de topic vacío una sola vez. */
    private final AtomicBoolean warnedEmptyTopic = new AtomicBoolean(false);

    /**
     * Constructor con inyección de dependencias.
     *
     * @param template template de Kafka
     * @param claims servicio de reclamo y marcado
     * @param outboxProps propiedades de configuración
     * @param delivery outbox propiedades del reclamo y de la DLT
     * @param outboxMetrics métricas del outbox
     * @param configuredTopic topic destino inyectado
     * @param pendingOrganizations organization lookup for the current rollout mode
     */
    public OutboxPoller(
            KafkaTemplate<Object, Object> template,
            OutboxClaimService claims,
            OutboxProperties outboxProps,
            OutboxDeliveryProperties delivery,
            OutboxMetrics outboxMetrics,
            @Value("${app.kafka.topics.roadmap-events:}") String configuredTopic,
            OutboxOrganizations pendingOrganizations
    ) {
        this.kafkaTemplate = template;
        this.claimService = claims;
        this.properties = outboxProps;
        this.deliveryProperties = delivery;
        this.metrics = outboxMetrics;
        this.topic = configuredTopic;
        this.organizations = pendingOrganizations;
    }

    /**
     * Reclama los eventos elegibles y los publica en el broker fuera de transacción.
     */
    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:3000}")
    public void publishPending() {
        if (Thread.currentThread().isInterrupted() || isTopicUnset()) {
            return;
        }

        for (UUID organizationId : organizations.pending()) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            Supplier<Boolean> publishBatch = () -> publishOrganizationBatch(organizationId);
            if (!OrganizationContext.withOrganization(organizationId, publishBatch)) {
                return;
            }
        }
    }

    private boolean publishOrganizationBatch(UUID organizationId) {
        List<OutboxEventEntity> batch = claimService.claimBatch(organizationId);
        for (OutboxEventEntity event : batch) {
            boolean keepGoing = publishEvent(event);
            if (!keepGoing || Thread.currentThread().isInterrupted()) {
                return false;
            }
        }
        return true;
    }

    private boolean isTopicUnset() {
        if (topic == null || topic.isBlank()) {
            if (warnedEmptyTopic.compareAndSet(false, true)) {
                log.warn("Topic de eventos de roadmap no configurado (app.kafka.topics.roadmap-events está vacío). "
                        + "El poller no publicará eventos hasta que se asigne un topic.");
            }
            return true;
        }
        return false;
    }

    private boolean publishEvent(OutboxEventEntity event) {
        try {
            kafkaTemplate.send(outboxRecord(topic, event))
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            if (claimService.markPublished(event.getId(), topic)) {
                log.info("Evento outbox publicado exitosamente: eventId={}, eventType={}, topic={}",
                        event.getEventId(), event.getEventType(), topic);
            } else {
                log.warn("El evento outbox ya no estaba reclamado al confirmar la publicación: eventId={}",
                        event.getEventId());
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupción durante el envío del evento: eventId={}, eventType={}. "
                            + "Queda PROCESSING hasta que venza el lock.",
                    event.getEventId(), event.getEventType());
            return false;
        } catch (Exception e) {
            handleFailure(event, e);
            return true;
        }
    }

    private static ProducerRecord<Object, Object> outboxRecord(String destination, OutboxEventEntity event) {
        ProducerRecord<Object, Object> record = new ProducerRecord<>(destination, event.getMessageKey(),
                event.getPayload());
        addHeader(record, "organization_id", event.getOrganizationId().toString());
        addHeader(record, CorrelationContext.TRACEPARENT, event.getTraceparent());
        addHeader(record, CorrelationContext.REQUEST_ID, event.getRequestId());
        return record;
    }

    private static void addHeader(ProducerRecord<Object, Object> record, String name, String value) {
        if (value != null && !value.isBlank()) {
            record.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleFailure(OutboxEventEntity event, Exception ex) {
        String error = resolveError(ex);
        OutboxClaimService.DeliveryResult result = claimService.markFailed(event.getId(), error);
        if (!result.updated()) {
            log.warn("El evento outbox ya no estaba reclamado al registrar el fallo: eventId={}",
                    event.getEventId());
            return;
        }
        if (result.terminal()) {
            log.error("Evento outbox agotó los reintentos: eventId={}, eventType={}, attempts={}, error={}",
                    event.getEventId(), event.getEventType(), result.attempts(), error);
            publishToDlt(event);
            return;
        }
        log.error("Fallo al publicar evento outbox en Kafka: eventId={}, eventType={}, attempts={}, error={}",
                event.getEventId(), event.getEventType(), result.attempts(), error);
    }

    private void publishToDlt(OutboxEventEntity event) {
        try {
            kafkaTemplate.send(outboxRecord(deliveryProperties.dltTopic(), event))
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            metrics.recordDltPublished();
            log.info("Evento outbox derivado a la DLT: eventId={}, eventType={}, dltTopic={}",
                    event.getEventId(), event.getEventType(), deliveryProperties.dltTopic());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            metrics.recordDltFailure();
            log.error("Interrupción al publicar en la DLT: eventId={}, dltTopic={}. La fila FAILED se conserva "
                            + "para redrive manual.",
                    event.getEventId(), deliveryProperties.dltTopic());
        } catch (Exception e) {
            metrics.recordDltFailure();
            log.error("No se pudo publicar en la DLT: eventId={}, dltTopic={}, error={}. La fila FAILED se "
                            + "conserva para redrive manual.",
                    event.getEventId(), deliveryProperties.dltTopic(), resolveError(e));
        }
    }

    private String resolveError(Exception ex) {
        String error = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
        return error != null ? error : ex.getClass().getSimpleName();
    }
}
