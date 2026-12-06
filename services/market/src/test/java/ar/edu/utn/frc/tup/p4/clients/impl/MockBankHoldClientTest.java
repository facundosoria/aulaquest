package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;

import java.util.List;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MockBankHoldClient} (US-138 T07, design KD2, KD14;
 * bank-hold "Mock confirm-hold sentinels", order-confirmation "Mock Banco
 * confirm behavior"). As an {@code @Primary} loopback, it always writes the
 * same outbox row {@link OutboxBankHoldClient} would, then, after commit,
 * routes a synthetic reply through the same {@link AccountingHoldEventHandler}
 * seam a real Kafka consumer would use.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class MockBankHoldClientTest {

    private static final Long ORDER_ID = 42L;
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final BigDecimal AMOUNT = new BigDecimal("350.00");

    @Mock
    private OutboxBankHoldClient delegate;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Mock
    private AccountingCollectivePurchaseEventHandler accountingCollectivePurchaseEventHandler;

    private LoopbackDispatcher loopbackDispatcher;
    private org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor executor;
    private final MessagingProperties messagingProperties = new MessagingProperties();
    private MockBankHoldClient client;
    private MockBankBalances balances;
    private TransactionTemplate transactionTemplateUnderTest;

    private ch.qos.logback.classic.Logger clientLogger;
    private ch.qos.logback.classic.Level originalLogLevel;

    @BeforeEach
    void setUp() {
        executor = new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("saga-loopback-bank-test-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.initialize();
        loopbackDispatcher = new LoopbackDispatcher(executor);

        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        transactionTemplateUnderTest = transactionTemplate;
        client = newClient();

        clientLogger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(MockBankHoldClient.class);
        originalLogLevel = clientLogger.getLevel();
        clientLogger.setLevel(ch.qos.logback.classic.Level.INFO);
    }

    private MockBankHoldClient newClient() {
        balances = new MockBankBalances(messagingProperties);
        return new MockBankHoldClient(delegate, loopbackDispatcher, outboxEventRepository,
                transactionTemplateUnderTest, accountingHoldEventHandler, balances,
                accountingCollectivePurchaseEventHandler);
    }

    @AfterEach
    void tearDown() {
        clientLogger.setLevel(originalLogLevel);
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private OutboxEventEntity commandRow(UUID rowId, String topic, String eventType) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(rowId)
                .aggregateType("ORDER")
                .aggregateId(ORDER_ID)
                .topic(topic)
                .eventType(eventType)
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
    }

    /**
     * Upper bound to wait for the handler call: the mock marks the command row
     * processed before it calls the handler, so seeing the row processed does
     * not yet mean the reply was handled.
     */
    private static final long DELIVERY_TIMEOUT_MS = 2000L;

    private static org.mockito.verification.VerificationWithTimeout delivered() {
        return org.mockito.Mockito.timeout(DELIVERY_TIMEOUT_MS);
    }

    private void triggerCommitAndAwaitDelivery(OutboxEventEntity row) throws InterruptedException {
        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();
        long deadline = System.currentTimeMillis() + 2000;
        while (!row.isProcessed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private BankHoldRequestDto requestFor(String studentId) {
        return new BankHoldRequestDto(String.valueOf(ORDER_ID), studentId, COURSE_ID, "DIRECT_PURCHASE", AMOUNT, null);
    }

    // ---- requestHold sentinels ----

    @Test
    @DisplayName("requestHold: any other studentId routes a HOLD_CREATED reply through the handler")
    void requestHold_shouldRouteHoldCreatedReply_forDefaultStudent() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), requestFor("usr-student-001"));
        assertThat(row.isProcessed()).isFalse();

        triggerCommitAndAwaitDelivery(row);

        assertThat(row.isProcessed()).isTrue();
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_CREATED");
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.correlationId()).isEqualTo(rowId.toString());
        assertThat(payload.holdId()).isEqualTo("hld-mock-" + ORDER_ID);
        assertThat(payload.expiresAt()).isAfter(Instant.now());
    }

    @Test
    @DisplayName("requestHold: routes HOLD_CREATED with holdId embedding request orderId UUID")
    void requestHold_shouldRouteHoldCreatedReply_withUuidInHoldId_whenOrderIdIsUuid() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        BankHoldRequestDto request = new BankHoldRequestDto(orderRef.toString(), "usr-student-001",
                COURSE_ID, "DIRECT_PURCHASE", AMOUNT, null);
        client.requestHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), request);

        triggerCommitAndAwaitDelivery(row);

        assertThat(row.isProcessed()).isTrue();
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_CREATED");
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.holdId()).isEqualTo("hld-mock-" + orderRef);
    }

    @Test
    @DisplayName("requestHold: INSUFFICIENT_FUNDS_STUDENT_ID routes a HOLD_REJECTED(INSUFFICIENT_FUNDS) reply")
    void requestHold_shouldRouteRejectedReply_forInsufficientFundsSentinel(CapturedOutput output)
            throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, TestOrganizations.ORG_A),
                requestFor(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID));

        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_REJECTED");
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.reason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(output.getAll()).contains("[MOCK]");
    }

    @Test
    @DisplayName("requestHold: a configured balance below the amount routes a HOLD_REJECTED(INSUFFICIENT_FUNDS) reply")
    void requestHold_shouldRouteRejectedReply_whenConfiguredBalanceIsTooLow() throws InterruptedException {
        messagingProperties.getMock().getBank().getBalances().put("student-poor:" + COURSE_ID, new BigDecimal("100"));
        client = newClient();
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.holds.commands", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, "student-poor", TestOrganizations.ORG_A), requestFor("student-poor"));

        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_REJECTED");
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.reason()).isEqualTo("INSUFFICIENT_FUNDS");
    }

    @Test
    @DisplayName("requestHold: a configured balance covering the amount routes a HOLD_CREATED reply")
    void requestHold_shouldRouteHoldCreated_whenConfiguredBalanceIsEnough() throws InterruptedException {
        messagingProperties.getMock().getBank().setDefaultBalance(new BigDecimal("1000"));
        client = newClient();
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.holds.commands", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, "student-rich", TestOrganizations.ORG_A), requestFor("student-rich"));

        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_CREATED");
    }

    @Test
    @DisplayName("requestHold: UNKNOWN_REJECTION_STUDENT_ID routes a HOLD_REJECTED(ACCOUNT_FROZEN) reply")
    void requestHold_shouldRouteRejectedReply_forUnknownRejectionSentinel() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, MockBankHoldClient.UNKNOWN_REJECTION_STUDENT_ID, TestOrganizations.ORG_A),
                requestFor(MockBankHoldClient.UNKNOWN_REJECTION_STUDENT_ID));

        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.reason()).isEqualTo("ACCOUNT_FROZEN");
    }

    @Test
    @DisplayName("requestHold: BANK_TIMEOUT_STUDENT_ID routes a HOLD_EXPIRED reply")
    void requestHold_shouldRouteExpiredReply_forTimeoutSentinel() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID, TestOrganizations.ORG_A),
                requestFor(MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID));

        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_EXPIRED");
    }

    @Test
    @DisplayName("requestHold: never dispatches before commit")
    void requestHold_shouldNeverDispatchBeforeCommit() {
        UUID rowId = UUID.randomUUID();
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        TransactionSynchronizationManager.initSynchronization();

        client.requestHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), requestFor("usr-student-001"));

        TransactionSynchronizationManager.clearSynchronization();
        org.mockito.Mockito.verify(delegate).append(any(SagaRouting.class), any(BankHoldRequestDto.class));
        org.mockito.Mockito.verify(accountingHoldEventHandler, org.mockito.Mockito.never()).handle(any());
    }

    // ---- confirmHold sentinels ----

    @Test
    @DisplayName("confirmHold: default studentId routes a HOLD_CONFIRMED reply carrying the originally requested amount")
    void confirmHold_shouldRouteConfirmedReply_withOriginalAmount() throws InterruptedException {
        UUID holdRowId = UUID.randomUUID();
        OutboxEventEntity holdRow = commandRow(holdRowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(holdRowId);
        when(outboxEventRepository.findById(holdRowId)).thenReturn(Optional.of(holdRow));
        TransactionSynchronizationManager.initSynchronization();
        client.requestHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), requestFor("usr-student-001"));
        triggerCommitAndAwaitDelivery(holdRow);
        String holdId = "hld-mock-" + ORDER_ID;

        UUID confirmRowId = UUID.randomUUID();
        OutboxEventEntity confirmRow = commandRow(confirmRowId, "accounting.events", "HOLD_CONFIRM_REQUESTED");
        when(delegate.appendConfirm(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class)))
                .thenReturn(confirmRowId);
        when(outboxEventRepository.findById(confirmRowId)).thenReturn(Optional.of(confirmRow));
        TransactionSynchronizationManager.initSynchronization();

        client.confirmHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A),
                new BankHoldConfirmRequestDto(null, holdId));
        triggerCommitAndAwaitDelivery(confirmRow);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered().times(2))
                .handle(envelopeCaptor.capture());
        EventEnvelope<?> confirmedEnvelope = envelopeCaptor.getAllValues().get(1);
        assertThat(confirmedEnvelope.eventType()).isEqualTo("HOLD_CONFIRMED");
        HoldEventDto payload = (HoldEventDto) confirmedEnvelope.payload();
        assertThat(payload.amount()).isEqualByComparingTo(AMOUNT);
    }

    @Test
    @DisplayName("confirmHold: CONFIRM_UNAVAILABLE_STUDENT_ID never routes a reply, order stays ITEM_PROVISIONED")
    void confirmHold_shouldNeverReply_forConfirmUnavailableSentinel() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CONFIRM_REQUESTED");
        when(delegate.appendConfirm(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.confirmHold(new SagaRouting(ORDER_ID, MockBankHoldClient.CONFIRM_UNAVAILABLE_STUDENT_ID, TestOrganizations.ORG_A),
                new BankHoldConfirmRequestDto(null, "hld-mock-42"));
        triggerCommitAndAwaitDelivery(row);

        org.mockito.Mockito.verify(accountingHoldEventHandler, org.mockito.Mockito.never()).handle(any());
    }

    @Test
    @DisplayName("confirmHold: CONFIRM_FAILED_STUDENT_ID routes a HOLD_REJECTED(INVALID_HOLD_STATE) reply")
    void confirmHold_shouldRouteRejectedReply_forConfirmFailedSentinel() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CONFIRM_REQUESTED");
        when(delegate.appendConfirm(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.confirmHold(new SagaRouting(ORDER_ID, MockBankHoldClient.CONFIRM_FAILED_STUDENT_ID, TestOrganizations.ORG_A),
                new BankHoldConfirmRequestDto(null, "hld-mock-42"));
        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_REJECTED");
        HoldEventDto payload = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(payload.reason()).isEqualTo("INVALID_HOLD_STATE");
    }

    // ---- releaseHold sentinels (D6) ----

    @Test
    @DisplayName("releaseHold: any non-sentinel holdId routes a HOLD_RELEASED reply")
    void releaseHold_shouldRouteReleasedReply_forAnyOtherHoldId() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_RELEASE_REQUESTED");
        when(delegate.appendRelease(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.releaseHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A),
                new BankHoldReleaseRequestDto(null, "hld-mock-42",
                        BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_RELEASED");
    }

    @Test
    @DisplayName("releaseHold with eventId: appends the row with that id and routes a HOLD_RELEASED reply")
    void releaseHold_shouldAppendWithGivenEventId_andRouteReleasedReply() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_RELEASE_REQUESTED");
        BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(null, "hld-mock-42",
                BankHoldReleaseReason.AUCTION_LOST);
        when(delegate.appendRelease(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class), org.mockito.ArgumentMatchers.eq(rowId)))
                .thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.releaseHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), request, rowId);
        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_RELEASED");
        HoldEventDto answer = (HoldEventDto) envelopeCaptor.getValue().payload();
        assertThat(answer.correlationId()).isEqualTo(rowId.toString());
    }

    @Test
    @DisplayName("releaseHold: RELEASE_UNAVAILABLE_HOLD_ID routes a HOLD_REJECTED reply (D6)")
    void releaseHold_shouldRouteRejectedReply_forReleaseUnavailableSentinel(CapturedOutput output)
            throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_RELEASE_REQUESTED");
        when(delegate.appendRelease(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.releaseHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A),
                new BankHoldReleaseRequestDto(null, MockBankHoldClient.RELEASE_UNAVAILABLE_HOLD_ID,
                        BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
        triggerCommitAndAwaitDelivery(row);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered()).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getValue().eventType()).isEqualTo("HOLD_REJECTED");
        assertThat(output.getAll()).contains("[MOCK]");
    }

    // ---- increaseHold (US-9472 T02) ----

    /**
     * Grants a mock hold of {@link #AMOUNT} for the student, through the
     * regular request-and-commit path.
     *
     * @param studentId the student owning the hold
     * @return the granted mock hold id
     */
    private String grantHold(String studentId) throws InterruptedException {
        UUID holdRowId = UUID.randomUUID();
        OutboxEventEntity holdRow = commandRow(holdRowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(holdRowId);
        when(outboxEventRepository.findById(holdRowId)).thenReturn(Optional.of(holdRow));
        TransactionSynchronizationManager.initSynchronization();
        client.requestHold(new SagaRouting(ORDER_ID, studentId, TestOrganizations.ORG_A), requestFor(studentId));
        triggerCommitAndAwaitDelivery(holdRow);
        return "hld-mock-" + ORDER_ID;
    }

    /**
     * Issues an increase and waits for the loopback to mark its row processed.
     *
     * @param studentId the student owning the hold
     * @param holdId the hold to increase
     * @param newTotal the requested new total
     * @return the increase command row
     */
    private OutboxEventEntity increase(String studentId, String holdId, String newTotal)
            throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_INCREASE_REQUESTED");
        when(delegate.appendIncrease(any(SagaRouting.class), any(BankHoldIncreaseRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();
        client.increaseHold(SagaRouting.goalContribution(7L, studentId, COURSE_ID, GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldIncreaseRequestDto(holdId, new BigDecimal(newTotal)));
        triggerCommitAndAwaitDelivery(row);
        return row;
    }

    /**
     * Captures the last reply routed through the handler, after
     * {@code expectedCalls} deliveries.
     *
     * @param expectedCalls total handler calls expected so far
     * @return the last routed envelope
     */
    private EventEnvelope<?> lastReply(int expectedCalls) {
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered().times(expectedCalls))
                .handle(envelopeCaptor.capture());
        return envelopeCaptor.getValue();
    }

    @Test
    @DisplayName("increaseHold: a granted hold answers HOLD_INCREASED with the new total, correlated to the row")
    void increaseHold_shouldRouteIncreasedReply_withNewTotal() throws InterruptedException {
        String holdId = grantHold("usr-student-001");

        OutboxEventEntity row = increase("usr-student-001", holdId, "500.00");

        assertThat(row.isProcessed()).isTrue();
        EventEnvelope<?> reply = lastReply(2);
        assertThat(reply.eventType()).isEqualTo("HOLD_INCREASED");
        HoldEventDto payload = (HoldEventDto) reply.payload();
        assertThat(payload.correlationId()).isEqualTo(row.getId().toString());
        assertThat(payload.holdId()).isEqualTo(holdId);
        assertThat(payload.amount()).isEqualByComparingTo("500.00");
    }

    @Test
    @DisplayName("increaseHold: a later confirm answers HOLD_CONFIRMED with the increased total")
    void increaseHold_shouldMakeConfirmAnswerTheNewTotal() throws InterruptedException {
        String holdId = grantHold("usr-student-001");
        increase("usr-student-001", holdId, "500.00");
        UUID confirmRowId = UUID.randomUUID();
        OutboxEventEntity confirmRow = commandRow(confirmRowId, "accounting.events", "HOLD_CONFIRM_REQUESTED");
        when(delegate.appendConfirm(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class)))
                .thenReturn(confirmRowId);
        when(outboxEventRepository.findById(confirmRowId)).thenReturn(Optional.of(confirmRow));
        TransactionSynchronizationManager.initSynchronization();

        client.confirmHold(new SagaRouting(ORDER_ID, "usr-student-001", TestOrganizations.ORG_A), new BankHoldConfirmRequestDto(null, holdId));
        triggerCommitAndAwaitDelivery(confirmRow);

        EventEnvelope<?> reply = lastReply(3);
        assertThat(reply.eventType()).isEqualTo("HOLD_CONFIRMED");
        assertThat(((HoldEventDto) reply.payload()).amount()).isEqualByComparingTo("500.00");
    }

    @Test
    @DisplayName("increaseHold: an unknown hold answers HOLD_REJECTED(HOLD_NOT_FOUND)")
    void increaseHold_shouldRouteRejectedReply_forUnknownHold() throws InterruptedException {
        increase("usr-student-001", "hld-unknown", "500.00");

        EventEnvelope<?> reply = lastReply(1);
        assertThat(reply.eventType()).isEqualTo("HOLD_REJECTED");
        HoldEventDto payload = (HoldEventDto) reply.payload();
        assertThat(payload.reason()).isEqualTo("HOLD_NOT_FOUND");
        assertThat(payload.holdId()).isEqualTo("hld-unknown");
    }

    @Test
    @DisplayName("increaseHold: a new total not above the held amount answers HOLD_REJECTED(INVALID_AMOUNT)")
    void increaseHold_shouldRouteRejectedReply_whenTheNewTotalIsNotHigher() throws InterruptedException {
        String holdId = grantHold("usr-student-001");

        increase("usr-student-001", holdId, AMOUNT.toPlainString());

        EventEnvelope<?> reply = lastReply(2);
        assertThat(reply.eventType()).isEqualTo("HOLD_REJECTED");
        assertThat(((HoldEventDto) reply.payload()).reason()).isEqualTo("INVALID_AMOUNT");
    }

    @Test
    @DisplayName("increaseHold: a configured balance below the difference answers HOLD_REJECTED(INSUFFICIENT_BALANCE)")
    void increaseHold_shouldRouteRejectedReply_whenTheBalanceIsShort() throws InterruptedException {
        messagingProperties.getMock().getBank().getBalances().put("student-poor:" + COURSE_ID, new BigDecimal("400"));
        client = newClient();
        String holdId = grantHold("student-poor");

        increase("student-poor", holdId, "500.00");

        EventEnvelope<?> reply = lastReply(2);
        assertThat(reply.eventType()).isEqualTo("HOLD_REJECTED");
        assertThat(((HoldEventDto) reply.payload()).reason()).isEqualTo("INSUFFICIENT_BALANCE");
    }

    // ---- collective holds and account deactivation (US-9472 T06) ----

    private static final String GOAL_REF = "5f0c2a3e-8a7b-4c1d-9e2f-1a2b3c4d5e6f";
    private static final String COLLECTIVE_PURCHASE = "COLLECTIVE_PURCHASE";
    private static final long ONE_DAY_SECONDS = 86_400L;
    private static final long DEFAULT_TTL_SECONDS = 300L;

    /**
     * Grants a hold through the regular request-and-commit path.
     *
     * @param routing routing of the command
     * @param request the hold request
     */
    private void grant(SagaRouting routing, BankHoldRequestDto request) throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();
        client.requestHold(routing, request);
        triggerCommitAndAwaitDelivery(row);
    }

    /**
     * Grants a collective hold of a goal contributor.
     *
     * @param studentId the contributor
     * @param amount coins to hold
     * @param ttlSeconds requested time to live, or {@code null}
     */
    private void grantCollective(String studentId, String amount, Long ttlSeconds) throws InterruptedException {
        grant(SagaRouting.goalContribution(7L, studentId, COURSE_ID, GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldRequestDto(GOAL_REF, studentId, COURSE_ID,
                COLLECTIVE_PURCHASE, new BigDecimal(amount), ttlSeconds));
    }

    /**
     * Releases a hold individually and waits for the loopback to mark the row processed.
     *
     * @param holdId the hold to release
     */
    private void release(String holdId) throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_RELEASE_REQUESTED");
        when(delegate.appendRelease(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();
        client.releaseHold(SagaRouting.goalContribution(7L, "s1", COURSE_ID, GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldReleaseRequestDto(null, holdId, BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
        triggerCommitAndAwaitDelivery(row);
    }

    /**
     * Captures every reply routed through the handler, after {@code expectedCalls} deliveries.
     *
     * @param expectedCalls total handler calls expected so far
     * @return the routed envelopes, in delivery order
     */
    private java.util.List<EventEnvelope> replies(int expectedCalls) {
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered().times(expectedCalls))
                .handle(envelopeCaptor.capture());
        return envelopeCaptor.getAllValues();
    }

    private static String collectiveHoldId(String studentId) {
        return collectiveHoldId(GOAL_REF, studentId, COURSE_ID);
    }

    private static String collectiveHoldId(String orderId, String studentId, String courseId) {
        UUID account = UUID.nameUUIDFromBytes((studentId + ":" + courseId).getBytes(StandardCharsets.UTF_8));
        return "hld-mock-" + orderId + "-" + account;
    }

    @Test
    @DisplayName("requestHold: a collective hold id fits the hold_id columns with ids of the maximum length")
    void requestHold_shouldFitTheHoldIdColumns_whenEveryIdHasTheMaximumLength() throws InterruptedException {
        String studentId = "a".repeat(ExternalId.MAX_LENGTH);
        String courseId = "c".repeat(ExternalId.MAX_LENGTH);

        grant(SagaRouting.goalContribution(7L, studentId, courseId, GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldRequestDto(GOAL_REF, studentId, courseId,
                COLLECTIVE_PURCHASE, new BigDecimal("40"), ONE_DAY_SECONDS));

        String holdId = ((HoldEventDto) replies(1).get(0).payload()).holdId();
        assertThat(holdId).isEqualTo(collectiveHoldId(GOAL_REF, studentId, courseId));
        assertThat(holdId).hasSizeLessThanOrEqualTo(GoalContributionEntity.CORRELATION_ID_LENGTH)
                .hasSizeLessThanOrEqualTo(OrderEntity.CORRELATION_ID_LENGTH);
    }

    @Test
    @DisplayName("requestHold: the same contributor gets distinct collective holds in distinct courses")
    void requestHold_shouldGrantDistinctHolds_forTheSameContributorInTwoCourses() throws InterruptedException {
        grant(SagaRouting.goalContribution(7L, "s1", COURSE_ID, GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldRequestDto(GOAL_REF, "s1", COURSE_ID,
                COLLECTIVE_PURCHASE, new BigDecimal("40"), ONE_DAY_SECONDS));
        grant(SagaRouting.goalContribution(8L, "s1", "OTHER", GOAL_REF, TestOrganizations.ORG_A),
                new BankHoldRequestDto(GOAL_REF, "s1", "OTHER",
                COLLECTIVE_PURCHASE, new BigDecimal("40"), ONE_DAY_SECONDS));

        assertThat(replies(2)).extracting(reply -> ((HoldEventDto) reply.payload()).holdId())
                .containsExactly(collectiveHoldId(GOAL_REF, "s1", COURSE_ID),
                        collectiveHoldId(GOAL_REF, "s1", "OTHER"))
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("requestHold: two contributors of the same goal get distinct holds, each from its own balance")
    void requestHold_shouldGrantDistinctHolds_forContributorsOfTheSameCollectiveOrder() throws InterruptedException {
        messagingProperties.getMock().getBank().setDefaultBalance(new BigDecimal("100"));
        client = newClient();

        grantCollective("s1", "40", ONE_DAY_SECONDS);
        grantCollective("s2", "40", ONE_DAY_SECONDS);

        java.util.List<EventEnvelope> replies = replies(2);
        assertThat(replies).extracting(EventEnvelope::eventType).containsOnly("HOLD_CREATED");
        assertThat(replies).extracting(reply -> ((HoldEventDto) reply.payload()).holdId())
                .containsExactlyInAnyOrder(collectiveHoldId("s1"), collectiveHoldId("s2"));
        assertThat(balances.balanceOf("s1", COURSE_ID)).contains(new BigDecimal("60"));
        assertThat(balances.balanceOf("s2", COURSE_ID)).contains(new BigDecimal("60"));
    }

    @Test
    @DisplayName("requestHold: a second hold with the same account and order_id is rejected, even after the first "
            + "one was released")
    void requestHold_shouldRejectARepeatedAccountAndOrder_whateverBecameOfTheFirstHold() throws InterruptedException {
        grantAuctionBid(1L, "s1", AUCTION_ORDER);
        release(((HoldEventDto) replies(1).get(0).payload()).holdId());

        grantAuctionBid(2L, "s1", AUCTION_ORDER);

        EventEnvelope second = replies(3).get(2);
        assertThat(second.eventType()).isEqualTo("HOLD_REJECTED");
        HoldEventDto rejection = (HoldEventDto) second.payload();
        assertThat(rejection.reason()).isEqualTo("HOLD_ALREADY_EXISTS");
        assertThat(rejection.holdId()).isNull();
    }

    @Test
    @DisplayName("requestHold: the same account with a new order_id, or another account with the same one, is granted")
    void requestHold_shouldGrant_whenTheOrderOrTheAccountIsNew() throws InterruptedException {
        grantAuctionBid(1L, "s1", AUCTION_ORDER);
        grantAuctionBid(2L, "s1", "7c1a6d2e-1b3f-4f6a-8d1c-3e5f7a9b0c2d");
        grantAuctionBid(3L, "s2", AUCTION_ORDER);

        assertThat(replies(3)).extracting(EventEnvelope::eventType).containsOnly("HOLD_CREATED");
        assertThat(replies(3)).extracting(reply -> ((HoldEventDto) reply.payload()).holdId())
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("requestHold: the same command delivered twice is answered with the same hold, a new one is rejected")
    void requestHold_shouldRegrantARedeliveredCommand_andRejectADifferentOneForTheSameOrder()
            throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        BankHoldRequestDto request = new BankHoldRequestDto(AUCTION_ORDER, "s1", COURSE_ID, "AUCTION_BID",
                new BigDecimal("40"), ONE_DAY_SECONDS);
        SagaRouting routing = SagaRouting.auctionBid(1L, "s1", COURSE_ID, TestOrganizations.ORG_A);
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_CREATE_REQUESTED");
        when(delegate.append(any(SagaRouting.class), any(BankHoldRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        for (int delivery = 0; delivery < 2; delivery++) {
            TransactionSynchronizationManager.initSynchronization();
            client.requestHold(routing, request);
            triggerCommitAndAwaitDelivery(row);
        }

        java.util.List<EventEnvelope> redelivered = replies(2);
        assertThat(redelivered).extracting(EventEnvelope::eventType).containsOnly("HOLD_CREATED");
        assertThat(redelivered).extracting(reply -> ((HoldEventDto) reply.payload()).holdId())
                .containsOnly(((HoldEventDto) redelivered.get(0).payload()).holdId());

        grantAuctionBid(2L, "s1", AUCTION_ORDER);

        assertThat(replies(3).get(2).eventType()).isEqualTo("HOLD_REJECTED");
    }

    private static final String AUCTION_ORDER = "0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10";

    private void grantAuctionBid(long bidId, String studentId, String orderId) throws InterruptedException {
        grant(SagaRouting.auctionBid(bidId, studentId, COURSE_ID, TestOrganizations.ORG_A),
                new BankHoldRequestDto(orderId, studentId, COURSE_ID, "AUCTION_BID", new BigDecimal("40"),
                        ONE_DAY_SECONDS));
    }

    @Test
    @DisplayName("requestHold: a collective hold expires after its ttl_seconds")
    void requestHold_shouldHonorTtlSeconds_forACollectiveHold() throws InterruptedException {
        Instant before = Instant.now();

        grantCollective("s1", "40", ONE_DAY_SECONDS);

        Instant expiresAt = ((HoldEventDto) replies(1).get(0).payload()).expiresAt();
        assertThat(expiresAt).isBetween(before.plusSeconds(ONE_DAY_SECONDS),
                Instant.now().plusSeconds(ONE_DAY_SECONDS));
    }

    @Test
    @DisplayName("requestHold: a direct purchase, or a hold without ttl_seconds, keeps the default 300 s")
    void requestHold_shouldKeepTheDefaultTtl_forADirectPurchaseOrAMissingTtl() throws InterruptedException {
        Instant before = Instant.now();

        grant(new SagaRouting(ORDER_ID, "s1", TestOrganizations.ORG_A), new BankHoldRequestDto(String.valueOf(ORDER_ID), "s1", COURSE_ID,
                "DIRECT_PURCHASE", AMOUNT, ONE_DAY_SECONDS));
        grantCollective("s2", "40", null);

        java.util.List<EventEnvelope> replies = replies(2);
        assertThat(replies).extracting(reply -> ((HoldEventDto) reply.payload()).expiresAt())
                .allSatisfy(expiresAt -> assertThat(expiresAt).isBetween(before.plusSeconds(DEFAULT_TTL_SECONDS),
                        Instant.now().plusSeconds(DEFAULT_TTL_SECONDS)));
        assertThat(replies).extracting(reply -> ((HoldEventDto) reply.payload()).holdId())
                .contains("hld-mock-" + ORDER_ID);
    }

    @Test
    @DisplayName("increaseHold and releaseHold: a collective hold is increased, then released with its new total")
    void collectiveHold_shouldBeIncreasedAndReleasedIndividually() throws InterruptedException {
        messagingProperties.getMock().getBank().setDefaultBalance(new BigDecimal("100"));
        client = newClient();
        grantCollective("s1", "40", ONE_DAY_SECONDS);
        replies(1);

        increase("s1", collectiveHoldId("s1"), "70");
        replies(2);
        assertThat(balances.balanceOf("s1", COURSE_ID)).contains(new BigDecimal("30"));
        release(collectiveHoldId("s1"));

        assertThat(replies(3)).extracting(EventEnvelope::eventType)
                .containsExactlyInAnyOrder("HOLD_CREATED", "HOLD_INCREASED", "HOLD_RELEASED");
        assertThat(balances.balanceOf("s1", COURSE_ID)).contains(new BigDecimal("100"));
    }

    @Test
    @DisplayName("increaseHold: a hold already released answers HOLD_REJECTED(HOLD_NOT_FOUND)")
    void increaseHold_shouldRouteRejectedReply_forAReleasedHold() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);
        replies(1);
        release(collectiveHoldId("s1"));
        replies(2);

        increase("s1", collectiveHoldId("s1"), "70");

        assertThat(replies(3)).filteredOn(reply -> "HOLD_REJECTED".equals(reply.eventType()))
                .singleElement()
                .extracting(reply -> ((HoldEventDto) reply.payload()).reason())
                .isEqualTo("HOLD_NOT_FOUND");
    }

    // ---- confirmCollectivePurchase (US-9474 T01, T02; US-9475 sentinel) ----

    /**
     * Requests the collective charge and returns the answer routed to the
     * collective purchase handler.
     *
     * @param holdIds expected holds
     * @param total expected total
     * @return the answer envelope
     */

    // ---- extendHoldsExpiry (US-9477 T01 / Task-9551) ----

    private void extend(String orderId, Instant newExpiresAt) throws InterruptedException {
        extend(orderId, COURSE_ID, newExpiresAt);
    }

    private void extend(String orderId, String courseId, Instant newExpiresAt) throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "HOLD_EXPIRY_EXTEND_REQUESTED");
        when(delegate.appendExtend(any(SagaRouting.class), any(HoldExpiryExtendRequestDto.class))).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();
        client.extendHoldsExpiry(SagaRouting.goal(55L, courseId, orderId, TestOrganizations.ORG_A),
                new HoldExpiryExtendRequestDto(orderId, courseId, newExpiresAt));
        triggerCommitAndAwaitDelivery(row);
    }

    private java.util.List<EventEnvelope> extendedReplies(int expectedCalls) {
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingHoldEventHandler, delivered().times(expectedCalls))
                .handleHoldsExpiryExtended(envelopeCaptor.capture());
        return envelopeCaptor.getAllValues();
    }

    @Test
    @DisplayName("extendHoldsExpiry: successfully extends unexpired collective holds and routes HOLDS_EXPIRY_EXTENDED")
    void extendHoldsExpiry_shouldExtendUnexpiredHolds() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);
        grantCollective("s2", "50", ONE_DAY_SECONDS);
        replies(2);

        Instant extension = Instant.now().plusSeconds(3 * ONE_DAY_SECONDS);
        extend(GOAL_REF, extension);

        java.util.List<EventEnvelope> results = extendedReplies(1);
        EventEnvelope reply = results.get(0);
        assertThat(reply.eventType()).isEqualTo("HOLDS_EXPIRY_EXTENDED");
        HoldsExpiryExtendedDto payload = (HoldsExpiryExtendedDto) reply.payload();
        assertThat(payload.orderId()).isEqualTo(GOAL_REF);
        assertThat(payload.extendedHoldIds()).containsExactlyInAnyOrder(
                collectiveHoldId("s1"), collectiveHoldId("s2"));
    }

    @Test
    @DisplayName("extendHoldsExpiry: returns empty extendedHoldIds when order has no unexpired holds")
    void extendHoldsExpiry_shouldReturnEmptyList_whenNoHoldsExist() throws InterruptedException {
        String nonExistentOrderId = UUID.randomUUID().toString();
        Instant extension = Instant.now().plusSeconds(2 * ONE_DAY_SECONDS);

        extend(nonExistentOrderId, extension);

        java.util.List<EventEnvelope> results = extendedReplies(1);
        EventEnvelope reply = results.get(0);
        assertThat(reply.eventType()).isEqualTo("HOLDS_EXPIRY_EXTENDED");
        HoldsExpiryExtendedDto payload = (HoldsExpiryExtendedDto) reply.payload();
        assertThat(payload.orderId()).isEqualTo(nonExistentOrderId);
        assertThat(payload.extendedHoldIds()).isEmpty();
    }

    @Test
    @DisplayName("extendHoldsExpiry: routes HOLD_REJECTED(INVALID_TTL) when new_expires_at is in the past")
    void extendHoldsExpiry_shouldReject_whenNewExpiresAtIsInThePast() throws InterruptedException {
        Instant past = Instant.now().minusSeconds(60);

        extend(GOAL_REF, past);

        assertThat(replies(1)).filteredOn(reply -> "HOLD_REJECTED".equals(reply.eventType()))
                .singleElement()
                .extracting(reply -> ((HoldEventDto) reply.payload()).reason())
                .isEqualTo("INVALID_TTL");
    }

    @Test
    @DisplayName("extendHoldsExpiry: routes HOLD_REJECTED(INVALID_TTL) when new_expires_at shortens any existing hold")
    void extendHoldsExpiry_shouldReject_whenShortensExistingHold() throws InterruptedException {
        grantCollective("s1", "40", 5 * ONE_DAY_SECONDS);
        replies(1);

        Instant shorter = Instant.now().plusSeconds(2 * ONE_DAY_SECONDS);
        extend(GOAL_REF, shorter);

        assertThat(replies(2)).filteredOn(reply -> "HOLD_REJECTED".equals(reply.eventType()))
                .singleElement()
                .extracting(reply -> ((HoldEventDto) reply.payload()).reason())
                .isEqualTo("INVALID_TTL");
    }

    @Test
    @DisplayName("extendHoldsExpiry: routes HOLD_REJECTED(INVALID_TTL) when new_expires_at exceeds 16 days limit")
    void extendHoldsExpiry_shouldReject_whenExceedsMaxTtlLimit() throws InterruptedException {
        Instant tooFar = Instant.now().plusSeconds(17 * ONE_DAY_SECONDS);

        extend(GOAL_REF, tooFar);

        assertThat(replies(1)).filteredOn(reply -> "HOLD_REJECTED".equals(reply.eventType()))
                .singleElement()
                .extracting(reply -> ((HoldEventDto) reply.payload()).reason())
                .isEqualTo("INVALID_TTL");
    }

    @Test
    @DisplayName("extendHoldsExpiry: routes HOLD_REJECTED(MALFORMED_COMMAND) when order_id is not a canonical UUID")
    void extendHoldsExpiry_shouldReject_whenOrderIdIsNotCanonicalUuid() throws InterruptedException {
        Instant extension = Instant.now().plusSeconds(3600);

        extend("not-a-uuid", extension);

        assertThat(replies(1)).filteredOn(reply -> "HOLD_REJECTED".equals(reply.eventType()))
                .singleElement()
                .extracting(reply -> ((HoldEventDto) reply.payload()).reason())
                .isEqualTo("MALFORMED_COMMAND");
    }

    private EventEnvelope<CollectivePurchaseEventDto> chargeCollective(List<String> holdIds, String total)
            throws InterruptedException {
        return chargeCollective(COURSE_ID, holdIds, total);
    }

    /**
     * Requests the collective charge of a goal of the given course and
     * returns the answer routed to the collective purchase handler.
     *
     * @param courseId course of the goal
     * @param holdIds expected holds
     * @param total expected total
     * @return the answer envelope
     */
    private EventEnvelope<CollectivePurchaseEventDto> chargeCollective(String courseId, List<String> holdIds,
            String total) throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = commandRow(rowId, "accounting.events", "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED");
        SagaRouting routing = SagaRouting.goal(9L, courseId, GOAL_REF, TestOrganizations.ORG_A);
        BankCollectivePurchaseConfirmRequestDto request = new BankCollectivePurchaseConfirmRequestDto(
                GOAL_REF, courseId, holdIds, new BigDecimal(total), GoalSettlementType.GOAL_REACHED);
        when(delegate.appendCollectiveConfirm(routing, request)).thenReturn(rowId);
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        client.confirmCollectivePurchase(routing, request);
        assertThat(row.isProcessed()).isFalse();
        triggerCommitAndAwaitDelivery(row);

        assertThat(row.isProcessed()).isTrue();
        ArgumentCaptor<EventEnvelope<CollectivePurchaseEventDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        org.mockito.Mockito.verify(accountingCollectivePurchaseEventHandler, delivered()).handle(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("confirmCollectivePurchase: every expected hold pending with the total charges them and answers "
            + "COLLECTIVE_PURCHASE_CONFIRMED")
    void confirmCollectivePurchase_shouldChargeAndConfirm_whenEveryHoldIsPending() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);
        grantCollective("s2", "60", ONE_DAY_SECONDS);

        EventEnvelope<CollectivePurchaseEventDto> answer =
                chargeCollective(List.of(collectiveHoldId("s1"), collectiveHoldId("s2")), "100");

        assertThat(answer.eventType()).isEqualTo("COLLECTIVE_PURCHASE_CONFIRMED");
        assertThat(answer.payload().orderId()).isEqualTo(GOAL_REF);
        assertThat(answer.payload().courseId()).isEqualTo(COURSE_ID);
        assertThat(answer.payload().reason()).isNull();
        assertThat(balances.amountOf(collectiveHoldId("s1"))).isEmpty();
        assertThat(balances.amountOf(collectiveHoldId("s2"))).isEmpty();
    }

    @Test
    @DisplayName("confirmCollectivePurchase: a released hold answers COLLECTIVE_PURCHASE_REJECTED with "
            + "HOLD_SET_MISMATCH and charges nobody")
    void confirmCollectivePurchase_shouldReject_whenAHoldIsMissing() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);
        grantCollective("s2", "60", ONE_DAY_SECONDS);
        balances.release(collectiveHoldId("s2"));

        EventEnvelope<CollectivePurchaseEventDto> answer =
                chargeCollective(List.of(collectiveHoldId("s1"), collectiveHoldId("s2")), "100");

        assertThat(answer.eventType()).isEqualTo("COLLECTIVE_PURCHASE_REJECTED");
        assertThat(answer.payload().reason()).isEqualTo("HOLD_SET_MISMATCH");
        assertThat(balances.amountOf(collectiveHoldId("s1"))).contains(new BigDecimal("40"));
    }

    @Test
    @DisplayName("confirmCollectivePurchase: holds that do not add up to the expected total are rejected")
    void confirmCollectivePurchase_shouldReject_whenTheTotalDiffers() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);

        EventEnvelope<CollectivePurchaseEventDto> answer =
                chargeCollective(List.of(collectiveHoldId("s1")), "50");

        assertThat(answer.eventType()).isEqualTo("COLLECTIVE_PURCHASE_REJECTED");
        assertThat(answer.payload().reason()).isEqualTo("HOLD_SET_MISMATCH");
        assertThat(balances.amountOf(collectiveHoldId("s1"))).contains(new BigDecimal("40"));
    }

    @Test
    @DisplayName("confirmCollectivePurchase: a course id containing reject answers COLLECTIVE_PURCHASE_REJECTED with "
            + "STUDENT_UNENROLLED and charges nobody (US-9475 sentinel)")
    void confirmCollectivePurchase_shouldReject_whenTheCourseIsTheRejectSentinel() throws InterruptedException {
        grantCollective("s1", "40", ONE_DAY_SECONDS);

        EventEnvelope<CollectivePurchaseEventDto> answer =
                chargeCollective("COURSE_PROG4_reject", List.of(collectiveHoldId("s1")), "40");

        assertThat(answer.eventType()).isEqualTo("COLLECTIVE_PURCHASE_REJECTED");
        assertThat(answer.payload().reason()).isEqualTo("STUDENT_UNENROLLED");
        assertThat(balances.amountOf(collectiveHoldId("s1"))).contains(new BigDecimal("40"));
    }
}
