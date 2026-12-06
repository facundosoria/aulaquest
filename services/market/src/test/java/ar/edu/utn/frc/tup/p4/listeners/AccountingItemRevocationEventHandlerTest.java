package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;

@ExtendWith(MockitoExtension.class)
@DisplayName("AccountingItemRevocationEventHandler: unit tests")
class AccountingItemRevocationEventHandlerTest {

    private static final String PRODUCER = "tema-08-accounting-service";
    private static final String STUDENT_ID = "usr-student-1";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private SagaCorrelationService sagaCorrelationService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PurchaseReviewService purchaseReviewService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingItemRevocationEventHandler handler;

    @BeforeEach
    void setUp() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager) {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(new SimpleTransactionStatus());
            }
        };

        handler = new AccountingItemRevocationEventHandler(
                processedEventService,
                sagaCorrelationService,
                orderRepository,
                purchaseReviewService,
                transactionTemplate
        );
    }

    private OrderEntity mockOrder(Long id, UUID orderRef) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .orderRef(orderRef)
                .status(OrderStatus.CANCELLED)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .build();
    }

    @Test
    @DisplayName("handleItemRevoked: dedupes and logs info for confirmed revocation")
    void handleItemRevoked_shouldDedupeAndLogInfo() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        String correlationId = "corr-1";
        OrderEntity order = mockOrder(10L, orderRef);

        when(sagaCorrelationService.resolve("corr-1"))
                .thenReturn(new SagaCorrelationService.Correlation(10L, "ITEM_REVOKE_REQUESTED", ORG_A));
        when(orderRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED")).thenReturn(true);

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                correlationId, orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevoked(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED");
        verifyNoInteractions(purchaseReviewService);
    }

    @Test
    @DisplayName("handleItemRevoked: logs idempotent info when revokedItemCount is 0")
    void handleItemRevoked_shouldLogIdempotentWhenCountIsZero() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(10L, orderRef);

        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED")).thenReturn(true);

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                "corr-zero", orderRef.toString(), STUDENT_ID, COURSE_ID, 0);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevoked(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED");
    }

    @Test
    @DisplayName("handleItemRevoked: duplicate event is no-op")
    void handleItemRevoked_duplicateShouldNoOp() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(10L, orderRef);

        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED")).thenReturn(false);

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                "corr-dup", orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevoked(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKED");
    }

    @Test
    @DisplayName("handleItemRevoked: unknown order logs warn without dedupe row")
    void handleItemRevoked_unknownOrder_shouldWarnAndAckWithoutDedupe() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();

        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.empty());

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                "corr-unknown", orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevoked(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
    }

    @Test
    @DisplayName("handleItemRevokeFailed: marks order for review and persists order")
    void handleItemRevokeFailed_shouldMarkForReviewAndPersistOrder() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        String correlationId = "corr-fail";
        OrderEntity order = mockOrder(20L, orderRef);

        when(sagaCorrelationService.resolve("corr-fail"))
                .thenReturn(new SagaCorrelationService.Correlation(20L, "ITEM_REVOKE_REQUESTED", ORG_A));
        when(orderRepository.findByIdAndDeletedFalse(20L)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, 20L)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED")).thenReturn(true);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                correlationId, orderRef.toString(), STUDENT_ID, COURSE_ID,
                "USER_NOT_FOUND", "User not found in Accounting");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevokeFailed(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED");
        verify(purchaseReviewService).markRevokeFailed(order, "USER_NOT_FOUND");
    }

    @Test
    @DisplayName("handleItemRevokeFailed: duplicate event is no-op")
    void handleItemRevokeFailed_duplicateShouldNoOp() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(20L, orderRef);

        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED")).thenReturn(false);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                "corr-dup-fail", orderRef.toString(), STUDENT_ID, COURSE_ID,
                "USER_NOT_FOUND", "User not found");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevokeFailed(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED");
        verify(purchaseReviewService, never()).markRevokeFailed(any(), any());
    }

    @Test
    @DisplayName("handleItemRevokeFailed: correlation resolution resolves order")
    void handleItemRevokeFailed_correlationResolutionResolvesOrder() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(30L, orderRef);

        when(sagaCorrelationService.resolve("corr-30"))
                .thenReturn(new SagaCorrelationService.Correlation(30L, "ITEM_REVOKE_REQUESTED", ORG_A));
        when(orderRepository.findByIdAndDeletedFalse(30L)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, 30L)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED")).thenReturn(true);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                "corr-30", orderRef.toString(), STUDENT_ID, COURSE_ID,
                "ITEM_NOT_OWNED", "Item not owned");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevokeFailed(envelope);

        verify(purchaseReviewService).markRevokeFailed(order, "ITEM_NOT_OWNED");
    }

    @Test
    @DisplayName("handleItemRevokeFailed: a goal contribution correlation never resolves an order by its id")
    void handleItemRevokeFailed_shouldFallBackToOrderRef_whenCorrelationIsAGoalContribution() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(60L, orderRef);

        when(sagaCorrelationService.resolve("corr-goal"))
                .thenReturn(new SagaCorrelationService.Correlation(
                        OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 50L, "HOLD_CREATE_REQUESTED", ORG_A));
        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, 60L)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED")).thenReturn(true);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                "corr-goal", orderRef.toString(), STUDENT_ID, COURSE_ID,
                "ITEM_NOT_OWNED", "Item not owned");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevokeFailed(envelope);

        verify(orderRepository, never()).findByIdAndDeletedFalse(50L);
        verify(purchaseReviewService).markRevokeFailed(order, "ITEM_NOT_OWNED");
    }

    @Test
    @DisplayName("handleItemRevoked: a goal contribution correlation with an unknown order ref is acked without dedupe")
    void handleItemRevoked_shouldWarnWithoutDedupe_whenCorrelationIsAGoalContribution() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();

        when(sagaCorrelationService.resolve("corr-goal"))
                .thenReturn(new SagaCorrelationService.Correlation(
                        OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 50L, "HOLD_CREATE_REQUESTED", ORG_A));
        when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.empty());

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                "corr-goal", orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevoked(envelope);

        verify(orderRepository, never()).findByIdAndDeletedFalse(any());
        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
    }

@Test
@DisplayName("handleItemRevoked: a revocation of organization A never records an order of organization B")
void handleItemRevoked_shouldRejectWithoutEffects_whenTheOrderBelongsToAnotherOrganization() {
    UUID orderRef = UUID.randomUUID();
    OrderEntity order = mockOrder(10L, orderRef);
    order.setOrganizationId(ORG_B);
    when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
    EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(UUID.randomUUID(), "ITEM_REVOKED", 1,
            Instant.now(), PRODUCER, new ItemRevokedPayloadDto(
                    "corr-x", orderRef.toString(), STUDENT_ID, COURSE_ID, 1)).withOrganization(ORG_A);

    assertThatThrownBy(() -> handler.handleItemRevoked(envelope)).isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, purchaseReviewService);
}

@Test
@DisplayName("handleItemRevokeFailed: a failure of organization A never marks an order of organization B")
void handleItemRevokeFailed_shouldRejectWithoutEffects_whenTheOrderBelongsToAnotherOrganization() {
    UUID orderRef = UUID.randomUUID();
    OrderEntity order = mockOrder(20L, orderRef);
    order.setOrganizationId(ORG_B);
    when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
    EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(UUID.randomUUID(),
            "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, new ItemRevokeFailedPayloadDto(
                    "corr-x", orderRef.toString(), STUDENT_ID, COURSE_ID, "USER_NOT_FOUND", "no"))
            .withOrganization(ORG_A);

    assertThatThrownBy(() -> handler.handleItemRevokeFailed(envelope))
            .isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, purchaseReviewService);
}

@Test
@DisplayName("handleItemRevokeFailed: a reply without organization_id is rejected even when its order is known")
void handleItemRevokeFailed_shouldRejectEventWithoutOrganization_whenItsOrderIsKnown() {
    UUID eventId = UUID.randomUUID();
    UUID orderRef = UUID.randomUUID();
    OrderEntity order = mockOrder(20L, orderRef);
    order.setOrganizationId(ORG_B);
    when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));

    assertThatThrownBy(() -> handler.handleItemRevokeFailed(new EventEnvelope<>(eventId, "ITEM_REVOKE_FAILED", 1,
            Instant.now(), PRODUCER, new ItemRevokeFailedPayloadDto(
                    "corr-x", orderRef.toString(), STUDENT_ID, COURSE_ID, "USER_NOT_FOUND", "no"))))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, purchaseReviewService);
}

@Test
@DisplayName("handleItemRevoked: a revocation without organization_id that names no order is retried and dead-lettered")
void handleItemRevoked_shouldBeUnresolved_whenAOrganizationEventNamesNoOrder() {
    UUID orderRef = UUID.randomUUID();
    when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.empty());
    EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(UUID.randomUUID(), "ITEM_REVOKED", 1,
            Instant.now(), PRODUCER, new ItemRevokedPayloadDto(
                    "corr-x", orderRef.toString(), STUDENT_ID, COURSE_ID, 1));

    assertThatThrownBy(() -> handler.handleItemRevoked(envelope))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, purchaseReviewService);
}

@Test
@DisplayName("handleItemRevoked: a revocation without organization_id is rejected even when its order exists")
void handleItemRevoked_shouldRejectAOrganizationEvent_afterTheCutOff() {
    AccountingItemRevocationEventHandler late = new AccountingItemRevocationEventHandler(processedEventService,
            sagaCorrelationService, orderRepository, purchaseReviewService,
            new TransactionTemplate(transactionManager));
    UUID orderRef = UUID.randomUUID();
    when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(mockOrder(10L, orderRef)));
    EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(UUID.randomUUID(), "ITEM_REVOKED", 1,
            Instant.now(), PRODUCER, new ItemRevokedPayloadDto(
                    "corr-x", orderRef.toString(), STUDENT_ID, COURSE_ID, 1));

    assertThatThrownBy(() -> late.handleItemRevoked(envelope)).isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, purchaseReviewService);
}

@Test
@DisplayName("handleItemRevokeFailed: order deleted before the transaction reload is skipped")
    void handleItemRevokeFailed_orderVanishedBeforeReloadSkipsReview() {
        UUID eventId = UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = mockOrder(40L, orderRef);

        when(sagaCorrelationService.resolve("corr-40"))
                .thenReturn(new SagaCorrelationService.Correlation(40L, "ITEM_REVOKE_REQUESTED", ORG_A));
        when(orderRepository.findByIdAndDeletedFalse(40L)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, 40L)).thenReturn(Optional.empty());
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, eventId, "ITEM_REVOKE_FAILED")).thenReturn(true);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                "corr-40", orderRef.toString(), STUDENT_ID, COURSE_ID,
                "ITEM_NOT_OWNED", "Item not owned");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "ITEM_REVOKE_FAILED", 1, Instant.now(), PRODUCER, payload).withOrganization(ORG_A);

        handler.handleItemRevokeFailed(envelope);

        verify(purchaseReviewService, never()).markRevokeFailed(any(), any());
    }
}
