package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link OutboxParameterCatalogPublisher} (tpi-market#273,
 * sections 4.3 and 7): on startup the snapshot is queued on
 * {@code market.events} with the key {@code T09_MARKET}, in the envelope
 * contratos-kafka v11 asks for, and a failure never stops the startup.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OutboxParameterCatalogPublisher: startup snapshot through the outbox")
class OutboxParameterCatalogPublisherTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private MessagingProperties messagingProperties;
    private OutboxParameterCatalogPublisher publisher;

    @BeforeEach
    void setUp() {
        messagingProperties = new MessagingProperties();
        OutboxWriter outboxWriter = new OutboxWriter(outboxEventRepository, objectMapper);
        publisher = new OutboxParameterCatalogPublisher(new ParameterCatalog(), outboxWriter, messagingProperties,
                new ActiveTransactionTemplate());
    }

    @Test
    @DisplayName("publishOnStartup: queues one PARAMETER_CATALOG row on market.events keyed T09_MARKET")
    void publishOnStartup_queuesCatalogRowOnDomainTopicWithOwnerKey() {
        publisher.publishOnStartup();

        OutboxEventEntity row = savedRow();
        assertThat(row.getTopic()).isEqualTo("market.events");
        assertThat(row.getMessageKey()).isEqualTo("T09_MARKET");
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_PARAMETER_CATALOG);
        assertThat(row.getAggregateId()).isEqualTo(OutboxParameterCatalogPublisher.CATALOG_AGGREGATE_ID);
        assertThat(row.getEventType()).isEqualTo("PARAMETER_CATALOG_DECLARED");
        assertThat(row.isProcessed()).isFalse();
    }

    @Test
    @DisplayName("publishOnStartup: the envelope has the six snake_case fields, event_version 1 and no organization_id")
    void publishOnStartup_serializesTheV11EnvelopeInSnakeCase() throws Exception {
        publisher.publishOnStartup();

        OutboxEventEntity row = savedRow();
        JsonNode envelope = objectMapper.readTree(row.getPayload());
        List<String> fields = new ArrayList<>();
        envelope.fieldNames().forEachRemaining(fields::add);

        assertThat(fields).containsExactly("event_id", "event_type", "event_version", "timestamp", "producer",
                "payload");
        assertThat(UUID.fromString(envelope.path("event_id").asText())).isEqualTo(row.getId());
        assertThat(envelope.path("event_type").asText()).isEqualTo("PARAMETER_CATALOG_DECLARED");
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.path("timestamp").asText()).endsWith("Z");
        assertThat(envelope.path("producer").asText()).isEqualTo("market-service");

        JsonNode payload = envelope.path("payload");
        List<String> payloadFields = new ArrayList<>();
        payload.fieldNames().forEachRemaining(payloadFields::add);
        assertThat(payloadFields).containsExactly("owner_microservice", "catalog_version", "parameters");
        assertThat(payload.path("owner_microservice").asText()).isEqualTo("T09_MARKET");
        assertThat(payload.path("catalog_version").asInt()).isEqualTo(ParameterCatalog.CATALOG_VERSION);
        assertThat(payload.path("parameters").isArray()).isTrue();
        assertThat(row.getPayload()).doesNotContain("organization_id", "ownerMicroservice", "catalogVersion");
    }

    @Test
    @DisplayName("publishOnStartup: topic and producer come from the configuration")
    void publishOnStartup_usesConfiguredTopicAndProducer() throws Exception {
        messagingProperties.getTopics().setMarketEvents("custom.market.events");
        messagingProperties.setProducer("custom-producer");

        publisher.publishOnStartup();

        OutboxEventEntity row = savedRow();
        assertThat(row.getTopic()).isEqualTo("custom.market.events");
        assertThat(objectMapper.readTree(row.getPayload()).path("producer").asText()).isEqualTo("custom-producer");
    }

    @Test
    @DisplayName("publishOnStartup: a failed outbox write is logged and never stops the startup")
    void publishOnStartup_outboxWriteFails_doesNotThrow() {
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenThrow(new IllegalStateException("database down"));

        assertThatCode(publisher::publishOnStartup).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("publishOnStartup: every startup queues a new event_id")
    void publishOnStartup_twice_usesNewEventIds() {
        publisher.publishOnStartup();
        publisher.publishOnStartup();

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).getId()).isNotEqualTo(captor.getAllValues().get(1).getId());
    }

    private OutboxEventEntity savedRow() {
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        return captor.getValue();
    }

    /**
     * Runs the callback as if a database transaction were active, which is
     * what {@link OutboxWriter} checks before writing.
     */
    private static final class ActiveTransactionTemplate extends TransactionTemplate {

        private static final long serialVersionUID = 1L;

        @Override
        public <T> T execute(TransactionCallback<T> action) {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                return action.doInTransaction(null);
            } finally {
                TransactionSynchronizationManager.setActualTransactionActive(false);
            }
        }
    }
}
