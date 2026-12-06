package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Scheduled relay from the outbox to Kafka. */
@Component
public final class OutboxKafkaRelay {

    /** Logger for relay delivery failures. */
    private static final Logger LOG = LoggerFactory.getLogger(OutboxKafkaRelay.class);

    /** Service that leases and completes durable outbox records. */
    private final OutboxClaimService claimService;
    /** Kafka producer used by the relay. */
    private final KafkaTemplate<String, String> kafkaTemplate;
    /** JSON mapper used to restore stored Kafka headers. */
    private final ObjectMapper objectMapper;
    /** Relay feature and scheduling configuration. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the scheduled outbox relay.
     * @param outboxClaimService leases and completes outbox records
     * @param producer Kafka producer used by the relay
     * @param mapper JSON mapper used to restore headers
     * @param integrationProperties relay feature and scheduling configuration
     */
    public OutboxKafkaRelay(OutboxClaimService outboxClaimService,
                            KafkaTemplate<String, String> producer,
                            ObjectMapper mapper,
                            KafkaIntegrationProperties integrationProperties) {
        this.claimService = outboxClaimService;
        this.kafkaTemplate = producer;
        this.objectMapper = mapper;
        this.properties = integrationProperties;
    }

    /** Polls in the background; failures are isolated per event and retried later. */
    @Scheduled(fixedDelayString = "${app.kafka.outbox.poll-delay-ms:1000}",
            initialDelayString = "${app.kafka.outbox.initial-delay-ms:10000}")
    public void relayScheduled() {
        if (properties.isOutboxEnabled()) {
            relayOnce();
        }
    }

    /** Sends one leased batch. */
    public void relayOnce() {
        for (IntegrationOutboxEvent event : claimService.claimDue()) {
            relay(event);
        }
    }

    private void relay(IntegrationOutboxEvent event) {
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(event.getTopic(),
                    event.getMessageKey(), event.getPayload());
            for (Map.Entry<String, byte[]> header : OutboxEventEnqueuer
                    .decodeHeaders(objectMapper, event.getHeadersJson()).entrySet()) {
                record.headers().add(header.getKey(), header.getValue());
            }
            // get() is intentional: marking published before Kafka acknowledges loses events.
            kafkaTemplate.send(record).get();
            claimService.published(event);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            claimService.failed(event);
        } catch (Exception exception) {
            LOG.warn("Could not relay outbox event {} to {}; it will be retried", event.getEventId(),
                    event.getTopic(), exception);
            claimService.failed(event);
        }
    }
}
