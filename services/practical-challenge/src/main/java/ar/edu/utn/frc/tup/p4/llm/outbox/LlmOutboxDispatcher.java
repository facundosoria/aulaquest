package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaHeaders;
import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;
import ar.edu.utn.frc.tup.p4.llm.kafka.LlmKafkaConfiguration;

import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/** Publishes durable ATTEMPT_CLOSED rows when the LLM topic is enabled. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.llm.kafka", name = "enabled", havingValue = "true")
public class LlmOutboxDispatcher {

    /** Durable outbox access. */
    private final LlmOutboxRepository repository;
    /** Plain JSON Kafka producer. */
    private final KafkaTemplate<String, String> kafkaTemplate;
    /** Topic and delivery timeout configuration. */
    private final LlmKafkaProperties properties;
    /** Transactional delivery-state transitions. */
    private final LlmOutboxDeliveryStateService deliveryStateService;
    /** Policy transitions for both new and previously stored events. */
    private final TutorEvaluationDeliveryService evaluationDeliveryService;

    /**
     * Creates the dispatcher.
     * @param outboxRepository durable outbox
     * @param template plain JSON producer
     * @param kafkaProperties topic and timeouts
     * @param stateService transactional delivery-state transitions
     * @param evaluationService limits and retention transitions
     */
    public LlmOutboxDispatcher(LlmOutboxRepository outboxRepository,
            @Qualifier(LlmKafkaConfiguration.TEMPLATE_BEAN) KafkaTemplate<String, String> template,
            LlmKafkaProperties kafkaProperties, LlmOutboxDeliveryStateService stateService,
            TutorEvaluationDeliveryService evaluationService) {
        this.repository = outboxRepository;
        this.kafkaTemplate = template;
        this.properties = kafkaProperties;
        this.deliveryStateService = stateService;
        this.evaluationDeliveryService = evaluationService;
    }

    /** Sends one bounded pending batch. */
    @Scheduled(fixedDelayString = "${app.llm.kafka.outbox-interval:2s}")
    public void dispatch() {
        repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                LlmOutboxStatus.PENDING, Instant.now()).forEach(this::review);
        repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                LlmOutboxStatus.HELD, Instant.now()).forEach(this::review);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void review(LlmOutboxEventEntity event) {
        try {
            evaluationDeliveryService.prepare(event.getId()).ifPresent(this::send);
        } catch (RuntimeException failure) {
            log.error("ATTEMPT_CLOSED event {} failed during review or delivery; the rest of the batch continues",
                    event.getId(), failure);
        }
    }

    private void send(LlmOutboxEventEntity event) {
        if (event.getOrganizationId() == null) {
            log.error("ATTEMPT_CLOSED event {} has no organization and is not sent", event.getId());
            return;
        }
        ProducerRecord<String, String> record = new ProducerRecord<>(
                properties.topic(), event.getAggregateId(), event.getEventBody());
        header(record, LlmKafkaHeaders.EVENT_ID, event.getId().toString());
        header(record, LlmKafkaHeaders.EVENT_TYPE, event.getEventType());
        header(record, LlmKafkaHeaders.ORGANIZATION_ID, event.getOrganizationId().toString());
        header(record, LlmKafkaHeaders.TRACEPARENT, event.getTraceparent());
        header(record, LlmKafkaHeaders.REQUEST_ID, event.getRequestId());
        try {
            kafkaTemplate.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            deliveryStateService.markPublished(event.getId());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            deliveryStateService.markFailed(event.getId(), interrupted);
        } catch (Exception failure) {
            log.warn("ATTEMPT_CLOSED delivery failed for attempt {}", event.getAggregateId(), failure);
            deliveryStateService.markFailed(event.getId(), failure);
        }
    }

    private void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }

}
