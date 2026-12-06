package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link OutboxResourceChangedPublisher} (tpi-market#445): the
 * envelope and routing of the outbox row, and the per-transaction dedup. The
 * transaction is simulated through {@link TransactionSynchronizationManager}.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OutboxResourceChangedPublisher: RESOURCE_CHANGED rows on market.events")
class OutboxResourceChangedPublisherTest {

    private static final String COURSE = "3f1c9a52-6e0b-4d5e-9a7c-1b2d3e4f5a6b";
    private static final UUID ORG = TestOrganizations.ORG_A;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private MessagingProperties messagingProperties;
    private OutboxResourceChangedPublisher publisher;

    @BeforeEach
    void setUp() {
        messagingProperties = new MessagingProperties();
        publisher = new OutboxResourceChangedPublisher(new OutboxWriter(outboxEventRepository, objectMapper),
                messagingProperties);
        beginTransaction();
    }

    @AfterEach
    void tearDown() {
        endTransaction();
    }

    @Test
    @DisplayName("publish: one RESOURCE_CHANGED row on market.events, keyed by course id, with the chest as aggregate")
    void publish_writesRoutedRow() {
        Optional<UUID> rowId = publisher.publish(ORG, COURSE, 12L, chest(12L));

        OutboxEventEntity row = savedRows(1).get(0);
        assertThat(rowId).contains(row.getId());
        assertThat(row.getTopic()).isEqualTo("market.events");
        assertThat(row.getMessageKey()).isEqualTo(COURSE);
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED);
        assertThat(row.getAggregateId()).isEqualTo(12L);
        assertThat(row.getOrganizationId()).isEqualTo(ORG);
        assertThat(row.getEventType()).isEqualTo("RESOURCE_CHANGED");
        assertThat(row.isProcessed()).isFalse();
    }

    @Test
    @DisplayName("publish: standard envelope with organization_id and a snake_case payload, scope ids as strings")
    void publish_serializesEnvelopeAndPayload() throws Exception {
        publisher.publish(ORG, COURSE, 12L, chest(12L));

        OutboxEventEntity row = savedRows(1).get(0);
        JsonNode envelope = objectMapper.readTree(row.getPayload());
        assertThat(fields(envelope)).containsExactly("event_id", "event_type", "event_version", "timestamp",
                "producer", "organization_id", "payload");
        assertThat(UUID.fromString(envelope.path("event_id").asText())).isEqualTo(row.getId());
        assertThat(envelope.path("event_type").asText()).isEqualTo("RESOURCE_CHANGED");
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.path("producer").asText()).isEqualTo("market-service");
        assertThat(envelope.path("organization_id").asText()).isEqualTo(ORG.toString());
        JsonNode payload = envelope.path("payload");
        assertThat(fields(payload)).containsExactly("resource", "scope", "audience");
        assertThat(payload.path("resource").asText()).isEqualTo("market.chests");
        assertThat(payload.path("audience").asText()).isEqualTo("course_staff");
        assertThat(fields(payload.path("scope"))).containsExactly("course_id", "chest_id");
        assertThat(payload.path("scope").path("course_id").asText()).isEqualTo(COURSE);
        assertThat(payload.path("scope").path("chest_id").isTextual()).isTrue();
        assertThat(payload.path("scope").path("chest_id").asText()).isEqualTo("12");
    }

    @Test
    @DisplayName("publish: topic and producer come from the configuration")
    void publish_usesConfiguredTopicAndProducer() throws Exception {
        messagingProperties.getTopics().setMarketEvents("custom.market.events");
        messagingProperties.setProducer("custom-producer");

        publisher.publish(ORG, COURSE, 12L, chest(12L));

        OutboxEventEntity row = savedRows(1).get(0);
        assertThat(row.getTopic()).isEqualTo("custom.market.events");
        assertThat(objectMapper.readTree(row.getPayload()).path("producer").asText()).isEqualTo("custom-producer");
    }

    @Test
    @DisplayName("dedup: the same resource and scope twice in one transaction writes one row")
    void publish_sameSignalTwice_writesOneRow() {
        Optional<UUID> first = publisher.publish(ORG, COURSE, 12L, chest(12L));
        Optional<UUID> second = publisher.publish(ORG, COURSE, 12L, chest(12L));

        assertThat(first).isPresent();
        assertThat(second).isEmpty();
        savedRows(1);
    }

    @Test
    @DisplayName("dedup: another scope or another organization is another row")
    void publish_differentScopeOrOrganization_writesEachRow() {
        publisher.publish(ORG, COURSE, 12L, chest(12L));
        publisher.publish(ORG, COURSE, 13L, chest(13L));
        publisher.publish(TestOrganizations.ORG_B, COURSE, 12L, chest(12L));

        savedRows(3);
    }

    @Test
    @DisplayName("dedup: a new transaction, or a REQUIRES_NEW one, writes the signal again")
    void publish_newTransaction_writesAgain() {
        publisher.publish(ORG, COURSE, 12L, chest(12L));
        List<TransactionSynchronization> outer = suspend();
        beginTransaction();
        publisher.publish(ORG, COURSE, 12L, chest(12L));
        endTransaction();
        resume(outer);
        publisher.publish(ORG, COURSE, 12L, chest(12L));
        endTransaction();
        beginTransaction();
        publisher.publish(ORG, COURSE, 12L, chest(12L));

        savedRows(3);
    }

    @Test
    @DisplayName("publish: without a transaction it fails and writes nothing")
    void publish_withoutTransaction_fails() {
        endTransaction();

        assertThatThrownBy(() -> publisher.publish(ORG, COURSE, 12L, chest(12L)))
                .isInstanceOf(IllegalStateException.class);
        verify(outboxEventRepository, never()).save(any());
    }

    private static ResourceChangedPayloadDto chest(long chestId) {
        return ResourceChangedPayloadDto.forCourseStaff("market.chests", COURSE, "chest_id", chestId);
    }

    @Test
    @DisplayName("payload: the scope is read-only and rejects null ids")
    void payload_copiesAndValidatesTheScope() {
        ResourceChangedPayloadDto payload = new ResourceChangedPayloadDto("market.chests",
                new java.util.HashMap<>(Map.of("course_id", COURSE)), "course_staff");

        assertThatThrownBy(() -> payload.scope().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ResourceChangedPayloadDto.forCourseStaff("market.chests", null, "chest_id", 1L))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ResourceChangedPayloadDto.forCourseStaff("market.chests", COURSE, "chest_id", null))
                .isInstanceOf(NullPointerException.class);
    }

    private List<OutboxEventEntity> savedRows(int count) {
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository, times(count)).save(captor.capture());
        return captor.getAllValues();
    }

    private static List<String> fields(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void endTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    /** What Spring does to the caller's synchronizations before a REQUIRES_NEW. */
    private static List<TransactionSynchronization> suspend() {
        List<TransactionSynchronization> suspended = TransactionSynchronizationManager.getSynchronizations();
        endTransaction();
        return suspended;
    }

    private static void resume(List<TransactionSynchronization> suspended) {
        beginTransaction();
        suspended.forEach(TransactionSynchronizationManager::registerSynchronization);
    }
}
