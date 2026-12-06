package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Pins the durable Market-side contract, not live Accounting support.
 */
class OutboxItemRevokeClientTest {

    private static final String ORDER_REF = "12345678-1234-4234-8234-123456789abc";
    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final com.fasterxml.jackson.databind.ObjectMapper mapper = new MappersConfig().objectMapper();
    private final MessagingProperties properties = new MessagingProperties();
    private final OutboxItemRevokeClient client = new OutboxItemRevokeClient(
            new OutboxWriter(repository, mapper), properties);

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void shouldAppendCanonicalRevokeInCallerTransaction() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        client.requestRevoke(new SagaRouting(42L, "student-1", TestOrganizations.ORG_A), request());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        OutboxEventEntity row = captor.getValue();
        assertThat(row.getAggregateType()).isEqualTo("ORDER");
        assertThat(row.getAggregateId()).isEqualTo(42L);
        assertThat(row.getMessageKey()).isEqualTo("student-1:course-1");
        assertThat(row.getTopic()).isEqualTo("accounting.events");
        assertThat(row.isProcessed()).isFalse();
        JsonNode envelope = mapper.readTree(row.getPayload());
        assertThat(envelope.size()).isEqualTo(7);
        assertThat(envelope.path("organization_id").asText()).isEqualTo(TestOrganizations.ORG_A.toString());
        assertThat(envelope.path("event_type").asText()).isEqualTo("ITEM_REVOKE_REQUESTED");
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.path("producer").asText()).isEqualTo("market-service");
        assertThat(envelope.path("event_id").asText()).isEqualTo(row.getId().toString());
        JsonNode payload = envelope.path("payload");
        assertThat(payload.size()).isEqualTo(5);
        assertThat(payload.path("correlation_id").asText()).isEqualTo(row.getId().toString());
        assertThat(payload.path("order_id").asText()).isEqualTo(ORDER_REF);
        assertThat(payload.path("revoke_reason").asText()).isEqualTo("PURCHASE_NOT_COMPLETED");
        assertThat(payload.has("item_instance_id")).isFalse();
        assertThat(payload.has("itemInstanceId")).isFalse();
    }

    @Test
    void shouldUseConfiguredAccountingTopic() {
        properties.getTopics().setAccountingHoldsCommands("accounting.contract-test.events");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        client.requestRevoke(new SagaRouting(42L, "student-1", TestOrganizations.ORG_A), request());
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getTopic()).isEqualTo("accounting.contract-test.events");
    }

    @Test
    void shouldRejectWithoutActiveTransaction() {
        assertThatThrownBy(() -> client.requestRevoke(new SagaRouting(42L, "student-1", TestOrganizations.ORG_A), request()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("active transaction");
        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNumericAndAbbreviatedOrderIds() {
        assertThatThrownBy(() -> payload("42")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> payload("1-1-1-1-1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvalidAccountAndReason() {
        assertThatThrownBy(() -> new ItemRevokeRequestedPayloadDto(null, ORDER_REF, "", "course-1",
                "PURCHASE_NOT_COMPLETED")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ItemRevokeRequestedPayloadDto(null, ORDER_REF, "student-1", "course-1",
                "OTHER")).isInstanceOf(IllegalArgumentException.class);
    }

    private static ItemRevokeRequestedPayloadDto request() {
        return payload(ORDER_REF);
    }

    private static ItemRevokeRequestedPayloadDto payload(String orderId) {
        return new ItemRevokeRequestedPayloadDto(null, orderId, "student-1", "course-1", "PURCHASE_NOT_COMPLETED");
    }
}
