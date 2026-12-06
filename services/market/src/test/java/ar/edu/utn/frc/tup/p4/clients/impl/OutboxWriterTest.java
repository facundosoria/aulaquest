package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayTrigger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link OutboxWriter} (US-138 T07, design KD4;
 * transactional-outbox spec). No active transaction must fail fast; with an
 * active transaction the written row carries the documented fields.
 */
@ExtendWith(MockitoExtension.class)
class OutboxWriterTest {

    private static final String TOPIC = "accounting.holds.commands";
    private static final Long ORDER_ID = 42L;
    private static final Long CONTRIBUTION_ID = 7L;
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private OutboxWriter outboxWriter;

    @BeforeEach
    void setUp() {
        outboxWriter = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
    }

    @Mock
    private ObjectProvider<OutboxRelayTrigger> relayTriggers;

    @Mock
    private OutboxRelayTrigger relayTrigger;

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private OutboxWriter wakingWriter(boolean wakeOnCommit) {
        MessagingProperties properties = new MessagingProperties();
        properties.getRelay().setWakeOnCommit(wakeOnCommit);
        return new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules(), relayTriggers,
                properties);
    }

    private void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private void appendOneRow(OutboxWriter writer) {
        writer.append(TOPIC, new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A), buildEnvelope());
    }

    @Test
    @DisplayName("append: the relay is woken only once the transaction commits (GitHub #358, Task #14241)")
    void append_shouldWakeTheRelayAfterCommit() {
        beginTransaction();
        when(relayTriggers.getIfAvailable()).thenReturn(relayTrigger);

        appendOneRow(wakingWriter(true));

        verify(relayTrigger, never()).requestRun();
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(relayTrigger).requestRun();
    }

    @Test
    @DisplayName("append: a rolled-back transaction never wakes the relay (GitHub #358, Task #14241)")
    void append_shouldNotWakeTheRelay_whenTheTransactionRollsBack() {
        beginTransaction();
        when(relayTriggers.getIfAvailable()).thenReturn(relayTrigger);

        appendOneRow(wakingWriter(true));

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(relayTrigger, never()).requestRun();
    }

    @Test
    @DisplayName("append: without a relay (mock or outbox-only transport) nothing is registered (GitHub #358, "
            + "Task #14241)")
    void append_shouldRegisterNothing_whenThereIsNoRelay() {
        beginTransaction();
        when(relayTriggers.getIfAvailable()).thenReturn(null);

        appendOneRow(wakingWriter(true));

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    @DisplayName("append: with wake-on-commit off nothing is registered and the relay is not looked up (GitHub #358, "
            + "Task #14241)")
    void append_shouldRegisterNothing_whenWakeOnCommitIsOff() {
        beginTransaction();

        appendOneRow(wakingWriter(false));

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        verifyNoInteractions(relayTriggers);
    }

    @Test
    @DisplayName("append: the two-argument writer never wakes a relay (GitHub #358, Task #14241)")
    void append_shouldRegisterNothing_forTheTwoArgumentWriter() {
        beginTransaction();

        appendOneRow(outboxWriter);

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    private EventEnvelope<Map<String, Object>> buildEnvelope() {
        return EventEnvelope.of("HOLD_CREATE_REQUESTED", "market-service", Map.of("orderId", ORDER_ID));
    }

    @Test
    @DisplayName("append: no active transaction throws IllegalStateException")
    void append_shouldThrowIllegalStateException_whenNoActiveTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        EventEnvelope<Map<String, Object>> envelope = buildEnvelope();

        assertThrows(IllegalStateException.class,
                () -> outboxWriter.append(TOPIC, new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A), envelope));
    }

    @Test
    @DisplayName("append: with an active transaction persists the documented row and returns eventId")
    void append_shouldPersistRow_whenTransactionActive() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        EventEnvelope<Map<String, Object>> envelope = buildEnvelope();
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UUID returnedId = outboxWriter.append(TOPIC, new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A), envelope);

        assertThat(returnedId).isEqualTo(envelope.eventId());
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(envelope.eventId());
        assertThat(saved.getAggregateType()).isEqualTo("ORDER");
        assertThat(saved.getAggregateId()).isEqualTo(ORDER_ID);
        assertThat(saved.getTopic()).isEqualTo(TOPIC);
        assertThat(saved.getEventType()).isEqualTo("HOLD_CREATE_REQUESTED");
        assertThat(saved.getPayload()).contains("HOLD_CREATE_REQUESTED").contains("orderId");
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.isProcessed()).isFalse();
        assertThat(saved.getMessageKey()).isNull();
        assertThat(saved.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
    }

    @Test
    @DisplayName("append: the serialized envelope carries the organization of the row, in snake_case, before the payload")
    void append_shouldSerializeTheOrganizationOfTheRoutingInTheEnvelope() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        outboxWriter.append(TOPIC, new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_B), buildEnvelope());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        String json = captor.getValue().getPayload();
        assertThat(json).contains("\"organization_id\":\"" + TestOrganizations.ORG_B + "\"")
                .doesNotContain("organizationId");
        assertThat(json.indexOf("\"producer\"")).isLessThan(json.indexOf("\"organization_id\""));
        assertThat(json.indexOf("\"organization_id\"")).isLessThan(json.indexOf("\"payload\""));
    }

    @Test
    @DisplayName("append: an envelope already stamped for another organization is refused, nothing is written")
    void append_shouldRefuseAnEnvelopeOfAnotherOrganization() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        EventEnvelope<Map<String, Object>> stamped = buildEnvelope().withOrganization(TestOrganizations.ORG_A);

        assertThrows(IllegalStateException.class, () -> outboxWriter.append(TOPIC,
                new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_B), stamped));

        verifyNoInteractions(outboxEventRepository);
    }

    @Test
    @DisplayName("append: every routing persists the organization of its aggregate row")
    void append_shouldPersistTheOrganizationOfTheRouting() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        outboxWriter.append(TOPIC, new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_B), buildEnvelope());
        outboxWriter.append(TOPIC, new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID,
                TestOrganizations.ORG_B), buildEnvelope());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(OutboxEventEntity::getOrganizationId)
                .containsExactly(TestOrganizations.ORG_B, TestOrganizations.ORG_B);
    }

    @Test
    @DisplayName("a routing cannot be built without an organization, so no outbox row can be written without one")
    void routing_shouldRejectAMissingOrganization() {
        org.assertj.core.api.Assertions.assertThatNullPointerException()
                .isThrownBy(() -> new SagaRouting(ORDER_ID, STUDENT_ID, null));
        org.assertj.core.api.Assertions.assertThatNullPointerException()
                .isThrownBy(() -> new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID, null));
    }

    @Test
    @DisplayName("append: a goal contribution routing writes a GOAL_CONTRIBUTION row keyed by course_id:order_id "
            + "(US-9472 T03)")
    void append_shouldPersistGoalContributionRow_keyedByGoal() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        EventEnvelope<Map<String, Object>> envelope = buildEnvelope();
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        outboxWriter.append(TOPIC, SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, COURSE_ID, "goal-ref-1", TestOrganizations.ORG_A),
                envelope);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(saved.getAggregateId()).isEqualTo(CONTRIBUTION_ID);
        assertThat(saved.getMessageKey()).isEqualTo(COURSE_ID + ":goal-ref-1");
        assertThat(saved.getId()).isEqualTo(envelope.eventId());
    }

    @Test
    @DisplayName("append: an OutboxRouting row keeps its aggregate type, aggregate id and message key (US-1052 T02)")
    void append_shouldPersistAggregateAndMessageKey_whenRoutedByOutboxRouting() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        EventEnvelope<Map<String, Object>> envelope =
                EventEnvelope.of("CATALOG_OFFER_PUBLISHED", "market-service", Map.of("offerId", "12"));
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UUID returnedId = outboxWriter.append("market.events",
                new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID, TestOrganizations.ORG_A), envelope);

        assertThat(returnedId).isEqualTo(envelope.eventId());
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getAggregateType()).isEqualTo("OFFER");
        assertThat(saved.getAggregateId()).isEqualTo(12L);
        assertThat(saved.getMessageKey()).isEqualTo(COURSE_ID);
        assertThat(saved.getEventType()).isEqualTo("CATALOG_OFFER_PUBLISHED");
        assertThat(saved.isProcessed()).isFalse();
    }

    @Test
    @DisplayName("append: an OutboxRouting row also requires an active transaction (US-1052 T02)")
    void append_shouldThrowIllegalStateException_whenRoutedByOutboxRoutingWithoutTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        OutboxRouting routing = new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID, TestOrganizations.ORG_A);
        EventEnvelope<Map<String, Object>> envelope = buildEnvelope();

        assertThrows(IllegalStateException.class, () -> outboxWriter.append("market.events", routing, envelope));
    }

    @Test
    @DisplayName("append: an offer notice is persisted with the application ObjectMapper as the contract JSON "
            + "(offerId as string, publishedAt as ISO-8601, no stock, no routing accessors) (US-1052 T02)")
    void append_shouldSerializeOfferNoticeAsContractJson_usingApplicationObjectMapper() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new MappersConfig().objectMapper());
        CatalogOfferNoticePayloadDto payload = new CatalogOfferNoticePayloadDto("12", COURSE_ID,
                "TPL_SHIELD_BASIC", "Escudo anti-error", ItemType.SHIELD, 120,
                Instant.parse("2026-10-05T13:00:00Z"));
        EventEnvelope<CatalogOfferNoticePayloadDto> envelope =
                EventEnvelope.of("CATALOG_OFFER_PUBLISHED", "market-service", payload);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        writer.append("market.events",
                new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID, TestOrganizations.ORG_A), envelope);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        assertThat(captor.getValue().getPayload()).endsWith("\"producer\":\"market-service\","
                + "\"organization_id\":\"" + TestOrganizations.ORG_A + "\","
                + "\"payload\":{\"offer_id\":\"12\",\"course_id\":\"COURSE_PROG4_2026\","
                + "\"template_id\":\"TPL_SHIELD_BASIC\",\"offer_name\":\"Escudo anti-error\","
                + "\"item_type\":\"SHIELD\",\"price\":120,\"published_at\":\"2026-10-05T13:00:00Z\"}}");
    }

    @Test
    @DisplayName("append: LIFE_PURCHASE_CONFIRMED is persisted with the application ObjectMapper and "
            + "orderId as the external UUID (US-6268 T03)")
    void append_shouldSerializeLifeEnvelopeWithOrderIdAsString_usingApplicationObjectMapper() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new MappersConfig().objectMapper());
        EventEnvelope<LifePurchaseConfirmedPayloadDto> envelope = EventEnvelope.of("LIFE_PURCHASE_CONFIRMED",
                "market-service", new LifePurchaseConfirmedPayloadDto(STUDENT_ID, "COURSE_PROG4_2026",
                        "c73e1c66-419b-4b21-b0db-6e65b7f1165d", 2, ORDER_ID));
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        writer.append("market.events", new SagaRouting(ORDER_ID, null, TestOrganizations.ORG_A), envelope);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(captor.capture());
        String json = captor.getValue().getPayload();
        assertThat(json).startsWith("{\"event_id\":\"" + envelope.eventId() + "\","
                + "\"event_type\":\"LIFE_PURCHASE_CONFIRMED\",\"event_version\":1,\"timestamp\":");
        assertThat(json).contains("\"producer\":\"market-service\","
                + "\"organization_id\":\"" + TestOrganizations.ORG_A + "\","
                + "\"payload\":{\"student_id\":\"usr-student-001\",\"course_id\":\"COURSE_PROG4_2026\","
                + "\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\",\"quantity\":2}}");
    }
}
