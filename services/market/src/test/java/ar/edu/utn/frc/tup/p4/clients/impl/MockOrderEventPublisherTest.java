package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MockOrderEventPublisher} (US-138 T07, design KD15;
 * order-events spec: "OrderEventPublisher port and mock implementation").
 * As an {@code @Primary} mock decorator, it always writes the same outbox
 * row {@link OutboxOrderEventPublisher} would, then, after commit, marks
 * that row processed and logs with the {@code [MOCK]} prefix instead of
 * producing to Kafka.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class MockOrderEventPublisherTest {

    private static final String TOPIC = "market.events";

    @Mock
    private OutboxOrderEventPublisher outboxOrderEventPublisher;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    @Mock
    private ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler accountingItemCreditFailedEventHandler;

    private LoopbackDispatcher loopbackDispatcher;
    private org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor executor;
    private MockOrderEventPublisher publisher;

    private ch.qos.logback.classic.Logger publisherLogger;
    private ch.qos.logback.classic.Level originalPublisherLogLevel;

    @BeforeEach
    void setUp() {
        executor = new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("saga-loopback-test-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.initialize();
        loopbackDispatcher = new LoopbackDispatcher(executor);

        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        publisher = new MockOrderEventPublisher(outboxOrderEventPublisher, loopbackDispatcher,
                outboxEventRepository, transactionTemplate, accountingItemCreditedEventHandler,
                accountingItemCreditFailedEventHandler);

        publisherLogger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(MockOrderEventPublisher.class);
        originalPublisherLogLevel = publisherLogger.getLevel();
        publisherLogger.setLevel(ch.qos.logback.classic.Level.INFO);
    }

    @AfterEach
    void tearDown() {
        publisherLogger.setLevel(originalPublisherLogLevel);
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private EventEnvelope<PurchaseConfirmedPayloadDto> buildEnvelope() {
        PurchaseConfirmedPayloadDto payload = new PurchaseConfirmedPayloadDto(
                "6f1c2e8a-9b3d-4a57-8e21-0c4d5f6a7b8c", "usr-student-001", "COURSE_PROG4_2026", "7",
                "Escudo anti-error", ItemType.SHIELD, 1, 350, "hld-mock-42", Instant.now(), 42L);
        return EventEnvelope.of("PURCHASE_CONFIRMED", "market-service", payload);
    }

    @Test
    @DisplayName("publish: writes through OutboxOrderEventPublisher, then after commit marks the row processed"
            + " and logs [MOCK] instead of producing to Kafka")
    void publish_shouldWriteOutboxRow_thenAfterCommitMarkProcessedAndLogMock(CapturedOutput output)
            throws InterruptedException {
        EventEnvelope<PurchaseConfirmedPayloadDto> envelope = buildEnvelope();
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("PURCHASE_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        verify(outboxOrderEventPublisher).publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);
        // Not delivered yet: only dispatched after commit.
        assertThat(row.isProcessed()).isFalse();

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        assertThat(row.isProcessed()).isTrue();
        assertThat(output.getAll()).contains("[MOCK]").contains(TOPIC);
    }

    @Test
    @DisplayName("publish: routes only through OutboxOrderEventPublisher, never a direct Kafka client call")
    void publish_shouldNeverCallKafkaDirectly() {
        TransactionSynchronizationManager.initSynchronization();
        EventEnvelope<PurchaseConfirmedPayloadDto> envelope = buildEnvelope();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationManager.clearSynchronization();
        verify(outboxOrderEventPublisher).publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);
    }

    @Test
    @DisplayName("publish: ITEM_CONFIRMED simulates ITEM_CREDITED and delivers it to AccountingItemCreditedEventHandler")
    void publish_shouldDeliverItemCredited_whenItemConfirmedPublished() throws InterruptedException {
        ItemConfirmedPayloadDto payload = shieldPayload("usr-student-001");
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", payload);

        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        assertThat(row.isProcessed()).isTrue();
        verify(accountingItemCreditedEventHandler, org.mockito.Mockito.timeout(2000)).handle(
                org.mockito.ArgumentMatchers.argThat(reply ->
                        TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    @Test
    @DisplayName("publish with a routing: a goal contributor's ITEM_CONFIRMED is written with that routing and also"
            + " gets the simulated ITEM_CREDITED (US-9474 T03)")
    void publishWithRouting_shouldWriteThatRoutingAndDeliverItemCredited() {
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", shieldPayload("usr-student-001"));
        SagaRouting routing = SagaRouting.goalItem(9L, "usr-student-001", TestOrganizations.ORG_A);
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION)
                .aggregateId(9L)
                .messageKey("usr-student-001")
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publish(TOPIC, routing, envelope);

        verify(outboxOrderEventPublisher).publish(TOPIC, routing, envelope);
        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        verify(accountingItemCreditedEventHandler, org.mockito.Mockito.timeout(2000)).handle(
                org.mockito.ArgumentMatchers.argThat(reply ->
                        TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    @Test
    @DisplayName("publish: timeout sentinel simulates no answer from Accounting")
    void publish_shouldNotDeliverItemCredited_whenTimeoutSentinelStudent() throws InterruptedException {
        ItemConfirmedPayloadDto payload = shieldPayload(MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID);
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", payload);

        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitLoopbackIdle();
        assertThat(row.isProcessed()).isTrue();
        org.mockito.Mockito.verifyNoInteractions(accountingItemCreditedEventHandler);
    }

    @Test
    @DisplayName("publish: credit failure sentinel simulates ITEM_CREDIT_FAILED from Accounting")
    void publish_shouldDeliverItemCreditFailed_whenFailureSentinelStudent() throws InterruptedException {
        ItemConfirmedPayloadDto payload = shieldPayload(MockOrderEventPublisher.ITEM_CREDIT_FAILED_STUDENT_ID);
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", payload);

        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        assertThat(row.isProcessed()).isTrue();
        org.mockito.Mockito.verifyNoInteractions(accountingItemCreditedEventHandler);
        verify(accountingItemCreditFailedEventHandler, org.mockito.Mockito.timeout(2000)).handle(
                org.mockito.ArgumentMatchers.argThat(reply ->
                        TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    @Test
    @DisplayName("publish: technical failure sentinel answers TECHNICAL_FAILURE first and ITEM_CREDITED on the resend "
            + "(tpi-market#427)")
    void publish_shouldAnswerTechnicalFailureThenCredit_whenTechnicalFailureSentinelStudent()
            throws InterruptedException {
        ItemConfirmedPayloadDto payload =
                shieldPayload(MockOrderEventPublisher.ITEM_CREDIT_TECHNICAL_FAILURE_STUDENT_ID);

        deliverItemConfirmed(payload);
        verify(accountingItemCreditFailedEventHandler, org.mockito.Mockito.timeout(2000)).handle(
                org.mockito.ArgumentMatchers.argThat(reply ->
                        "TECHNICAL_FAILURE".equals(reply.payload().reason())));
        org.mockito.Mockito.verifyNoInteractions(accountingItemCreditedEventHandler);

        deliverItemConfirmed(payload);
        verify(accountingItemCreditedEventHandler, org.mockito.Mockito.timeout(2000)).handle(any());
        verify(accountingItemCreditFailedEventHandler, org.mockito.Mockito.times(1)).handle(any());
    }

    private void deliverItemConfirmed(ItemConfirmedPayloadDto payload) throws InterruptedException {
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", payload);
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();
        awaitDelivery(row);
    }

    @Test
    @DisplayName("publish: without reply handlers the row is still delivered and no simulated reply is produced")
    void publish_shouldSkipSimulatedReply_whenPublisherHasNoReplyHandlers(CapturedOutput output)
            throws InterruptedException {
        MockOrderEventPublisher publisherWithoutHandlers = new MockOrderEventPublisher(
                outboxOrderEventPublisher, loopbackDispatcher, outboxEventRepository,
                new TransactionTemplate(transactionManager));

        ItemConfirmedPayloadDto payload = shieldPayload("usr-student-001");
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of("ITEM_CONFIRMED", "market-service", payload);

        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType("ORDER")
                .aggregateId(42L)
                .topic(TOPIC)
                .eventType("ITEM_CONFIRMED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisherWithoutHandlers.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitLoopbackIdle();
        assertThat(row.isProcessed()).isTrue();
        // The reply path logs before invoking its handler: its absence proves the reply was skipped.
        assertThat(output.getAll())
                .contains("Publishing event")
                .doesNotContain("Item credited by Accounting")
                .doesNotContain("Item credit failed by Accounting");
    }

    private void awaitDelivery(OutboxEventEntity row) {
        await().atMost(Duration.ofSeconds(2)).until(row::isProcessed);
    }

    /**
     * Drains the loopback executor so negative assertions run after every
     * queued delivery (including the simulated reply) has finished.
     */
    private void awaitLoopbackIdle() throws InterruptedException {
        // Graceful shutdown of the underlying pool: ThreadPoolTaskExecutor.shutdown() would call
        // shutdownNow() here (this test executor does not wait for tasks), dropping queued deliveries.
        executor.getThreadPoolExecutor().shutdown();
        assertThat(executor.getThreadPoolExecutor().awaitTermination(2, TimeUnit.SECONDS)).isTrue();
    }

    private static ItemConfirmedPayloadDto shieldPayload(String studentId) {
        return ItemConfirmedPayloadDto.builder()
                .studentId(studentId)
                .courseId("COURSE_PROG4_2026")
                .orderId("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f")
                .catalogItemId("tmpl-1")
                .itemName("Escudo")
                .itemType(ItemType.SHIELD)
                .effect("ABSORB_FAILURE")
                .maxCharges(3)
                .aggregateOrderId(42L)
                .build();
    }
}
