package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldConfirmSettlement;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link OutboxBankHoldClient} (US-138 T07, design D1, KD4,
 * KD5; bank-hold spec). Delegates to {@link OutboxWriter}, routed to the
 * externalized Accounting command topic, filling {@code correlationId} on
 * the confirm/release commands with the envelope's own {@code eventId}
 * before serializing (design Interfaces: "The port fills correlationId").
 */
@ExtendWith(MockitoExtension.class)
class OutboxBankHoldClientTest {

    private static final String TOPIC = "accounting.events";
    private static final Long ORDER_ID = 42L;
    private static final UUID ORDER_REF = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String STUDENT_ID = "usr-student-001";
    private static final Long CONTRIBUTION_ID = 7L;
    private static final Long BID_ID = 11L;
    private static final String GOAL_COURSE_ID = "COURSE_PROG4_2026";
    private static final String GOAL_KEY = GOAL_COURSE_ID + ":" + ORDER_REF;

    @Mock
    private OutboxWriter outboxWriter;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private MessagingProperties messagingProperties;

    private OutboxBankHoldClient client;

    @BeforeEach
    void setUp() {
        messagingProperties = new MessagingProperties();
        client = new OutboxBankHoldClient(outboxWriter, messagingProperties);
    }

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private SagaRouting routing() {
        return new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A);
    }

    @Test
    @DisplayName("requestHold: writes an outbox command to accounting.events with canonical UUID orderId")
    void requestHold_shouldWriteOutboxCommand() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());
        BankHoldRequestDto request = new BankHoldRequestDto(
                ORDER_REF.toString(), STUDENT_ID, "COURSE_PROG4_2026", "DIRECT_PURCHASE",
                new BigDecimal("350.00"), null);

        client.requestHold(routing(), request);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().payload()).isEqualTo(request);
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_CREATE_REQUESTED");
        assertThat(envelopeCaptor.getValue().producer()).isEqualTo("market-service");
        BankHoldRequestDto sent = (BankHoldRequestDto) envelopeCaptor.getValue().payload();
        assertThat(UUID.fromString(sent.orderId())).isEqualTo(ORDER_REF);
    }

    @Test
    @DisplayName("confirmHold: writes an outbox command with correlationId filled from the envelope's own eventId")
    void confirmHold_shouldFillCorrelationId_fromEnvelopeEventId() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());
        BankHoldConfirmRequestDto request = new BankHoldConfirmRequestDto(null, "hld-77");

        client.confirmHold(routing(), request);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("HOLD_CONFIRM_REQUESTED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        BankHoldConfirmRequestDto sent = (BankHoldConfirmRequestDto) envelope.payload();
        assertThat(sent.correlationId()).isEqualTo(envelope.eventId().toString());
        assertThat(sent.holdId()).isEqualTo("hld-77");
    }

    @Test
    @DisplayName("confirmHold: a settlement reaches the wire, and a confirm without one omits the field "
            + "(tpi-accounting#453)")
    void confirmHold_shouldSerializeTheSettlement_onlyWhenGiven() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient realClient = new OutboxBankHoldClient(writer, messagingProperties);

        realClient.confirmHold(routing(),
                new BankHoldConfirmRequestDto(null, "hld-77", BankHoldConfirmSettlement.AUCTION_LOST));
        realClient.confirmHold(routing(), new BankHoldConfirmRequestDto(null, "hld-78"));

        ArgumentCaptor<OutboxEventEntity> rows = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository, org.mockito.Mockito.times(2)).save(rows.capture());
        assertThat(rows.getAllValues().get(0).getPayload()).contains("\"settlement\":\"AUCTION_LOST\"");
        assertThat(rows.getAllValues().get(1).getPayload()).doesNotContain("settlement");
    }

    @Test
    @DisplayName("confirmHold with eventId: the command carries the given event id as envelope id and correlationId")
    void confirmHold_shouldUseGivenEventId_whenProvided() {
        UUID eventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(eventId);

        client.confirmHold(routing(), new BankHoldConfirmRequestDto(null, "hld-77"), eventId);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventId()).isEqualTo(eventId);
        assertThat(envelope.eventType()).isEqualTo("HOLD_CONFIRM_REQUESTED");
        BankHoldConfirmRequestDto sent = (BankHoldConfirmRequestDto) envelope.payload();
        assertThat(sent.correlationId()).isEqualTo(eventId.toString());
        assertThat(sent.holdId()).isEqualTo("hld-77");
    }

    @Test
    @DisplayName("confirmHold with null eventId: generates a new one like the plain overload")
    void confirmHold_shouldGenerateEventId_whenNullGiven() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());

        client.confirmHold(routing(), new BankHoldConfirmRequestDto(null, "hld-77"), null);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventId()).isNotNull();
    }

    @Test
    @DisplayName("releaseHold: writes an outbox command with correlationId filled from the envelope's own eventId, "
            + "preserving releaseReason")
    void releaseHold_shouldFillCorrelationId_fromEnvelopeEventId() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());
        BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(null, "hld-77",
                BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);

        client.releaseHold(routing(), request);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("HOLD_RELEASE_REQUESTED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        BankHoldReleaseRequestDto sent = (BankHoldReleaseRequestDto) envelope.payload();
        assertThat(sent.correlationId()).isEqualTo(envelope.eventId().toString());
        assertThat(sent.holdId()).isEqualTo("hld-77");
        assertThat(sent.releaseReason()).isEqualTo(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);
    }

    @Test
    @DisplayName("releaseHold with eventId: the command carries the given event id as envelope id and correlationId")
    void releaseHold_shouldUseGivenEventId_whenProvided() {
        UUID eventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(eventId);
        BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(null, "hld-77",
                BankHoldReleaseReason.AUCTION_LOST);

        client.releaseHold(routing(), request, eventId);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventId()).isEqualTo(eventId);
        assertThat(envelope.eventType()).isEqualTo("HOLD_RELEASE_REQUESTED");
        BankHoldReleaseRequestDto sent = (BankHoldReleaseRequestDto) envelope.payload();
        assertThat(sent.correlationId()).isEqualTo(eventId.toString());
        assertThat(sent.releaseReason()).isEqualTo(BankHoldReleaseReason.AUCTION_LOST);
    }

    @Test
    @DisplayName("releaseHold with null eventId: generates a new one like the plain overload")
    void releaseHold_shouldGenerateEventId_whenNullGiven() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());

        client.releaseHold(routing(), new BankHoldReleaseRequestDto(null, "hld-77",
                BankHoldReleaseReason.AUCTION_LOST), null);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing()), envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventId()).isNotNull();
    }

    @Test
    @DisplayName("append: returns the persisted row's eventId, so a mock loopback can correlate its reply")
    void append_shouldReturnEventId() {
        UUID eventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(eventId);
        BankHoldRequestDto request = new BankHoldRequestDto(
                String.valueOf(ORDER_ID), STUDENT_ID, "COURSE_PROG4_2026", "DIRECT_PURCHASE",
                new BigDecimal("350.00"), null);

        UUID result = client.append(routing(), request);

        assertThat(result).isEqualTo(eventId);
    }

    @Test
    @DisplayName("requestHold: a goal contribution hold is written as a GOAL_CONTRIBUTION row keyed by "
            + "course_id:order_id "
            + "(US-9472 T03, BDD 1)")
    void requestHold_shouldWriteGoalContributionRow_keyedByGoal() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient goalClient = new OutboxBankHoldClient(writer, messagingProperties);
        BankHoldRequestDto request = new BankHoldRequestDto(
                ORDER_REF.toString(), STUDENT_ID, GOAL_COURSE_ID, "COLLECTIVE_PURCHASE",
                new BigDecimal("50.00"), 3600L);

        goalClient.requestHold(goalRouting(), request);

        ArgumentCaptor<OutboxEventEntity> rowCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(rowCaptor.capture());
        OutboxEventEntity row = rowCaptor.getValue();
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(row.getAggregateId()).isEqualTo(CONTRIBUTION_ID);
        assertThat(row.getMessageKey()).isEqualTo(GOAL_KEY);
        assertThat(row.getEventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_CREATE);
        assertThat(row.getTopic()).isEqualTo(TOPIC);
    }

    @Test
    @DisplayName("requestHold: an auction bid hold is written as an AUCTION_BID row with the bid id, keyed by "
            + "student_id:course_id (US-11436 T02, DEC-038)")
    void requestHold_shouldWriteAuctionBidRow_keyedByBiddersAccount() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient bidClient = new OutboxBankHoldClient(writer, messagingProperties);
        BankHoldRequestDto request = new BankHoldRequestDto(
                ORDER_REF.toString(), STUDENT_ID, GOAL_COURSE_ID, "AUCTION_BID",
                new BigDecimal("120.00"), 3600L);

        bidClient.requestHold(SagaRouting.auctionBid(BID_ID, STUDENT_ID, GOAL_COURSE_ID, TestOrganizations.ORG_A), request);

        ArgumentCaptor<OutboxEventEntity> rowCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(rowCaptor.capture());
        OutboxEventEntity row = rowCaptor.getValue();
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_AUCTION_BID);
        assertThat(row.getAggregateId()).isEqualTo(BID_ID);
        assertThat(row.getMessageKey()).isEqualTo(STUDENT_ID + ":" + GOAL_COURSE_ID);
        assertThat(row.getEventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_CREATE);
        assertThat(row.getTopic()).isEqualTo(TOPIC);
        assertThat(row.getPayload()).contains("\"order_id\":\"" + ORDER_REF + "\"")
                .contains("\"order_type\":\"AUCTION_BID\"");
    }

    @Test
    @DisplayName("increaseHold: writes a HOLD_INCREASE_REQUESTED command carrying the request as is (US-9472 T02)")
    void increaseHold_shouldWriteIncreaseCommand() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());
        BankHoldIncreaseRequestDto request = new BankHoldIncreaseRequestDto("hld-77", new BigDecimal("250.00"));
        SagaRouting routing = goalRouting();

        client.increaseHold(routing, request);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("HOLD_INCREASE_REQUESTED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo(request);
    }

    @Test
    @DisplayName("appendIncrease: returns the persisted row's eventId, so a mock loopback can correlate its reply")
    void appendIncrease_shouldReturnEventId() {
        UUID eventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(eventId);

        UUID result = client.appendIncrease(goalRouting(),
                new BankHoldIncreaseRequestDto("hld-77", new BigDecimal("250.00")));

        assertThat(result).isEqualTo(eventId);
    }

    @Test
    @DisplayName("increaseHold: a goal contribution increase is written as a GOAL_CONTRIBUTION row keyed by "
            + "course_id:order_id (US-9472 T02)")
    void increaseHold_shouldWriteGoalContributionRow_keyedByGoal() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient goalClient = new OutboxBankHoldClient(writer, messagingProperties);

        goalClient.increaseHold(goalRouting(),
                new BankHoldIncreaseRequestDto("hld-77", new BigDecimal("250.00")));

        ArgumentCaptor<OutboxEventEntity> rowCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(rowCaptor.capture());
        OutboxEventEntity row = rowCaptor.getValue();
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(row.getAggregateId()).isEqualTo(CONTRIBUTION_ID);
        assertThat(row.getMessageKey()).isEqualTo(GOAL_KEY);
        assertThat(row.getEventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_INCREASE);
        assertThat(row.getTopic()).isEqualTo(TOPIC);
        assertThat(row.getPayload()).contains("\"hold_id\":\"hld-77\"").contains("\"new_total_amount\":250.00");
    }

    @Test
    @DisplayName("confirmCollectivePurchase: delegates to OutboxWriter with generated eventId, "
            + "aggregate GOAL, and COLLECTIVE_PURCHASE_CONFIRM_REQUESTED")
    void confirmCollectivePurchase_shouldDelegateToOutboxWriterWithAggregateGoalAndEventType() {
        SagaRouting routing = SagaRouting.goal(10L, GOAL_COURSE_ID, ORDER_REF.toString(), TestOrganizations.ORG_A);
        BankCollectivePurchaseConfirmRequestDto request = new BankCollectivePurchaseConfirmRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, List.of("hld-1", "hld-2"),
                new BigDecimal("500.00"), GoalSettlementType.GOAL_FORFEITED);

        client.confirmCollectivePurchase(routing, request);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing), envelopeCaptor.capture());

        EventEnvelope envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventId()).isNotNull();
        assertThat(envelope.eventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM);
        assertThat(envelope.producer()).isEqualTo("market-service");
        BankCollectivePurchaseConfirmRequestDto payload =
                (BankCollectivePurchaseConfirmRequestDto) envelope.payload();
        assertThat(payload.orderId()).isEqualTo(ORDER_REF.toString());
        assertThat(payload.settlement()).isEqualTo(GoalSettlementType.GOAL_FORFEITED);
    }

    @Test
    @DisplayName("confirmCollectivePurchase: preserves existing eventId when provided for recovery")
    void confirmCollectivePurchase_shouldPreserveExistingEventId_whenProvided() {
        UUID existingEventId = UUID.randomUUID();
        SagaRouting routing = SagaRouting.goal(10L, GOAL_COURSE_ID, ORDER_REF.toString(), TestOrganizations.ORG_A);
        BankCollectivePurchaseConfirmRequestDto request = new BankCollectivePurchaseConfirmRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, List.of("hld-1"),
                new BigDecimal("250.00"), GoalSettlementType.GOAL_REACHED);

        client.confirmCollectivePurchase(routing, request, existingEventId);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(routing), envelopeCaptor.capture());

        EventEnvelope envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventId()).isEqualTo(existingEventId);
        BankCollectivePurchaseConfirmRequestDto payload =
                (BankCollectivePurchaseConfirmRequestDto) envelope.payload();
        assertThat(payload.orderId()).isEqualTo(ORDER_REF.toString());
    }

    @Test
    @DisplayName("confirmCollectivePurchase: writes a GOAL row keyed course_id:order_id, payload in snake_case "
            + "(US-9474 T01)")
    void confirmCollectivePurchase_shouldWriteGoalRow_keyedByGoal() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient goalClient = new OutboxBankHoldClient(writer, messagingProperties);

        UUID eventId = goalClient.appendCollectiveConfirm(
                SagaRouting.goal(ORDER_ID, GOAL_COURSE_ID, ORDER_REF.toString(), TestOrganizations.ORG_A),
                new BankCollectivePurchaseConfirmRequestDto(ORDER_REF.toString(), GOAL_COURSE_ID,
                        List.of("hld-1", "hld-2"), new BigDecimal("1200.00"), GoalSettlementType.GOAL_REACHED));

        ArgumentCaptor<OutboxEventEntity> rowCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(rowCaptor.capture());
        OutboxEventEntity row = rowCaptor.getValue();
        assertThat(row.getId()).isEqualTo(eventId);
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(row.getAggregateId()).isEqualTo(ORDER_ID);
        assertThat(row.getMessageKey()).isEqualTo(GOAL_KEY);
        assertThat(row.getEventType()).isEqualTo("COLLECTIVE_PURCHASE_CONFIRM_REQUESTED");
        assertThat(row.getPayload())
                .doesNotContain("correlation_id")
                .contains("\"order_id\":\"" + ORDER_REF + "\"")
                .contains("\"expected_hold_ids\":[\"hld-1\",\"hld-2\"]")
                .contains("\"expected_total_amount\":1200.00")
                .contains("\"settlement\":\"GOAL_REACHED\"");
    }

    private static SagaRouting goalRouting() {
        return SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, GOAL_COURSE_ID, ORDER_REF.toString(), TestOrganizations.ORG_A);
    }

    private static SagaRouting collectiveGoalRouting() {
        return SagaRouting.goal(55L, GOAL_COURSE_ID, ORDER_REF.toString(), TestOrganizations.ORG_A);
    }

    @Test
    @DisplayName("extendHoldsExpiry: writes an outbox command to accounting.events for collective goal")
    void extendHoldsExpiry_shouldWriteOutboxCommand() {
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(UUID.randomUUID());
        Instant newExpiresAt = Instant.parse("2026-11-20T10:00:00Z");
        HoldExpiryExtendRequestDto request = new HoldExpiryExtendRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, newExpiresAt);

        client.extendHoldsExpiry(collectiveGoalRouting(), request);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(collectiveGoalRouting()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("HOLD_EXPIRY_EXTEND_REQUESTED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo(request);
    }

    @Test
    @DisplayName("appendExtend: returns the persisted row's eventId, so a mock loopback can correlate its reply")
    void appendExtend_shouldReturnEventId() {
        UUID eventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(eventId);

        Instant newExpiresAt = Instant.parse("2026-11-20T10:00:00Z");
        HoldExpiryExtendRequestDto request = new HoldExpiryExtendRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, newExpiresAt);

        UUID result = client.appendExtend(collectiveGoalRouting(), request);

        assertThat(result).isEqualTo(eventId);
    }

    @Test
    @DisplayName("extendHoldsExpiry: preserves existing eventId when provided for recovery (US-9477 T03 / Task-9553)")
    void extendHoldsExpiry_shouldPreserveExistingEventId() {
        UUID existingEventId = UUID.randomUUID();
        when(outboxWriter.append(eq(TOPIC), any(SagaRouting.class), any())).thenReturn(existingEventId);
        Instant newExpiresAt = Instant.parse("2026-11-20T10:00:00Z");
        HoldExpiryExtendRequestDto request = new HoldExpiryExtendRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, newExpiresAt);

        client.extendHoldsExpiry(collectiveGoalRouting(), request, existingEventId);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxWriter).append(eq(TOPIC), eq(collectiveGoalRouting()), envelopeCaptor.capture());
        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventId()).isEqualTo(existingEventId);
        assertThat(envelope.eventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_EXTEND);
        assertThat(envelope.payload()).isEqualTo(request);
    }

    @Test
    @DisplayName("extendHoldsExpiry: a goal hold expiry extension is written as a GOAL row keyed by "
            + "course_id:order_id (US-9477 T01)")
    void extendHoldsExpiry_shouldWriteGoalRow_keyedByGoal() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        OutboxWriter writer = new OutboxWriter(outboxEventRepository, new ObjectMapper().findAndRegisterModules());
        OutboxBankHoldClient goalClient = new OutboxBankHoldClient(writer, messagingProperties);

        Instant newExpiresAt = Instant.parse("2026-11-20T10:00:00Z");
        HoldExpiryExtendRequestDto request = new HoldExpiryExtendRequestDto(
                ORDER_REF.toString(), GOAL_COURSE_ID, newExpiresAt);

        goalClient.extendHoldsExpiry(collectiveGoalRouting(), request);

        ArgumentCaptor<OutboxEventEntity> rowCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(rowCaptor.capture());
        OutboxEventEntity row = rowCaptor.getValue();
        assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(row.getAggregateId()).isEqualTo(55L);
        assertThat(row.getMessageKey()).isEqualTo(GOAL_KEY);
        assertThat(row.getEventType()).isEqualTo(OutboxBankHoldClient.EVENT_TYPE_EXTEND);
        assertThat(row.getTopic()).isEqualTo(TOPIC);
        assertThat(row.getPayload()).contains("\"order_id\":\"" + ORDER_REF + "\"")
                .contains("\"course_id\":\"" + GOAL_COURSE_ID + "\"")
                .contains("\"new_expires_at\":\"2026-11-20T10:00:00Z\"");
    }
}
