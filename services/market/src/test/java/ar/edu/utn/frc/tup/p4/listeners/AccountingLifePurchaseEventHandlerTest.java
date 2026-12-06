package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.LifePurchaseRejectionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Unit tests for {@link AccountingLifePurchaseEventHandler} (US-6268 T04, US-7697 T08).
 */
@ExtendWith(MockitoExtension.class)
class AccountingLifePurchaseEventHandlerTest {

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private LifePurchaseRejectionService lifePurchaseRejectionService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PurchaseReviewService purchaseReviewService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingLifePurchaseEventHandler handler;

    private final LifePurchaseRejectedPayloadDto rejectedPayload = new LifePurchaseRejectedPayloadDto(
            "c73e1c66-419b-4b21-b0db-6e65b7f1165d", "usr-1", "COURSE_PROG4_2026", 1, "ACCOUNT_INACTIVE", "inactiva");

    private OrderEntity rejectedOrder(UUID organization) {
        return OrderEntity.builder().organizationId(organization).id(5L)
                .orderRef(UUID.fromString(rejectedPayload.orderId())).build();
    }

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        handler = new AccountingLifePurchaseEventHandler(processedEventService, lifePurchaseRejectionService,
                new TransactionTemplate(transactionManager), orderRepository, purchaseReviewService
        );
    }

    @Nested
    @DisplayName("LIFE_PURCHASE_REJECTED handling")
    class LifePurchaseRejectedHandling {

        @Test
        @DisplayName("A first LIFE_PURCHASE_REJECTED is recorded and applied in one transaction")
        void firstEventIsApplied() {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", rejectedPayload).withOrganization(TestOrganizations.ORG_A);
            when(orderRepository.findByOrderRef(UUID.fromString(rejectedPayload.orderId())))
                    .thenReturn(Optional.of(rejectedOrder(TestOrganizations.ORG_A)));
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_PURCHASE_REJECTED")).thenReturn(true);

            handler.handle(envelope);

            verify(lifePurchaseRejectionService).markUncredited(rejectedPayload);
            verify(transactionManager).commit(any());
        }

        @Test
        @DisplayName("A redelivery with the same eventId is not processed again")
        void duplicateIsNoOp() {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", rejectedPayload).withOrganization(TestOrganizations.ORG_A);
            when(orderRepository.findByOrderRef(UUID.fromString(rejectedPayload.orderId())))
                    .thenReturn(Optional.of(rejectedOrder(TestOrganizations.ORG_A)));
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_PURCHASE_REJECTED")).thenReturn(false);

            handler.handle(envelope);

            verify(lifePurchaseRejectionService, never()).markUncredited(any());
        }

        @Test
        @DisplayName("A rejection of organization A never marks an order of organization B")
        void crossedOrganizationIsRejectedWithoutEffects() {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope = EventEnvelope
                    .of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", rejectedPayload)
                    .withOrganization(TestOrganizations.ORG_A);
            when(orderRepository.findByOrderRef(UUID.fromString(rejectedPayload.orderId())))
                    .thenReturn(Optional.of(rejectedOrder(TestOrganizations.ORG_B)));

            assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MalformedEventException.class);

            verifyNoInteractions(processedEventService, lifePurchaseRejectionService);
        }

        @Test
        @DisplayName("A rejection that carries its organization and names no order is still recorded under it")
        void carryingEventWithoutOrderIsStillApplied() {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope = EventEnvelope
                    .of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", rejectedPayload)
                    .withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_PURCHASE_REJECTED")).thenReturn(true);

            handler.handle(envelope);

            verify(lifePurchaseRejectionService).markUncredited(rejectedPayload);
        }

        @Test
        @DisplayName("A legacy rejection that names no order is retried and dead-lettered, writing nothing")
        void legacyEventWithoutOrderIsUnresolved() {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", rejectedPayload);

            assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MissingOrganizationEventException.class);

            verifyNoInteractions(processedEventService, lifePurchaseRejectionService);
        }

        @Test
        @DisplayName("a rejection without organization_id is retried even when its order exists")
        void eventWithoutOrganizationIsRetriedWithKnownOrder() {
            AccountingLifePurchaseEventHandler late = new AccountingLifePurchaseEventHandler(processedEventService,
                    lifePurchaseRejectionService, new TransactionTemplate(transactionManager), orderRepository,
                    purchaseReviewService);
            when(orderRepository.findByOrderRef(UUID.fromString(rejectedPayload.orderId())))
                    .thenReturn(Optional.of(rejectedOrder(TestOrganizations.ORG_A)));

            assertThatThrownBy(() -> late.handle(EventEnvelope.of("LIFE_PURCHASE_REJECTED",
                    "tema-08-accounting-service", rejectedPayload)))
                    .isInstanceOf(MissingOrganizationEventException.class);

            verifyNoInteractions(processedEventService, lifePurchaseRejectionService);
        }

        @Test
        @DisplayName("Another event type, or a missing payload, is ignored without a dedupe row")
        void otherEventIsIgnored() {
            handler.handle(EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", rejectedPayload));
            handler.handle(EventEnvelope.of("LIFE_PURCHASE_REJECTED", "tema-08-accounting-service", null));

            verifyNoInteractions(processedEventService, lifePurchaseRejectionService);
        }
    }

    @Nested
    @DisplayName("LIFE_CREDITED handling (US-7697 T08)")
    class LifeCreditedHandling {

        private final UUID orderRef = UUID.fromString("11111111-2222-3333-4444-555555555555");
        private final String studentId = "usr-1";
        private final String courseId = "COURSE_PROG4_2026";

        private OrderEntity createOrder(Long id, UUID ref, ItemType itemType, Integer quantity, boolean deleted) {
            return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(id)
                    .orderRef(ref)
                    .studentId(studentId)
                    .courseId(courseId)
                    .itemType(itemType)
                    .quantity(quantity)
                    .status(OrderStatus.CONFIRMED)
                    .deleted(deleted)
                    .build();
        }

        @Test
        @DisplayName("Shortfall detected when livesAwarded is less than purchased quantity snapshot")
        void shortfallDetected_whenLivesAwardedLessThanQuantity() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 3, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 42L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verify(purchaseReviewService).markLifeCreditShortfall(order, 1, 3);
            verify(transactionManager).commit(any());
        }

        @Test
        @DisplayName("Zero credit counts as shortfall when purchased quantity was positive")
        void zeroCredit_countsAsShortfall() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 1, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 42L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 0, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verify(purchaseReviewService).markLifeCreditShortfall(order, 0, 1);
        }

        @Test
        @DisplayName("Full credit (livesAwarded equals quantity) is logged without review mark")
        void fullCredit_isLoggedWithoutReviewMark() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 2, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 42L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 2, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(purchaseReviewService);
        }

        @Test
        @DisplayName("Excess credit (livesAwarded greater than quantity) is logged without review mark")
        void excessCredit_isLoggedWithoutReviewMark() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 2, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 42L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 3, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(purchaseReviewService);
        }

        @Test
        @DisplayName("Legacy order with null quantity snapshot skips shortfall comparison and marks no review")
        void legacyOrder_withNullQuantity_skipsCheck() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, null, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 42L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(purchaseReviewService);
        }

        @Test
        @DisplayName("Non-purchase movementType is acknowledged and ignored")
        void nonPurchaseMovementType_isIgnored() {
            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.CHALLENGE_RECOVERY_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(orderRepository, processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("Missing or blank sourceReferenceId is ignored with warning, writing no dedupe row")
        void missingSourceReferenceId_isIgnored() {
            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, "   ");
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(orderRepository, processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("Unknown order reference is acknowledged with warning, writing no dedupe row")
        void unknownOrder_isIgnored() {
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.empty());

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload)
                            .withOrganization(TestOrganizations.ORG_A);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("A credit of organization A never touches an order of organization B")
        void crossedOrganizationIsRejectedWithoutEffects() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 3, false);
            order.setOrganizationId(TestOrganizations.ORG_B);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));
            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload)
                            .withOrganization(TestOrganizations.ORG_A);

            assertThatThrownBy(() -> handler.handleLifeCredited(envelope))
                    .isInstanceOf(MalformedEventException.class);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("A credit without organization_id that names no order is retried and dead-lettered, writing nothing")
        void legacyEventWithoutOrderIsUnresolved() {
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.empty());
            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload);

            assertThatThrownBy(() -> handler.handleLifeCredited(envelope))
                    .isInstanceOf(MissingOrganizationEventException.class);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("a credit without organization_id is rejected even when its order exists")
        void eventWithoutOrganizationIsRetriedWithKnownOrder() {
            AccountingLifePurchaseEventHandler late = new AccountingLifePurchaseEventHandler(processedEventService,
                    lifePurchaseRejectionService, new TransactionTemplate(transactionManager), orderRepository,
                    purchaseReviewService);
            when(orderRepository.findByOrderRef(orderRef))
                    .thenReturn(Optional.of(createOrder(42L, orderRef, ItemType.LIFE, 3, false)));
            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());

            assertThatThrownBy(() -> late.handleLifeCredited(
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload)))
                    .isInstanceOf(MissingOrganizationEventException.class);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("Soft-deleted order is excluded and ignored without dedupe row")
        void softDeletedOrder_isIgnored() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 2, true);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload)
                            .withOrganization(TestOrganizations.ORG_A);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("Non-LIFE order is ignored with warning, writing no dedupe row")
        void nonLifeOrder_isIgnored() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.SHIELD, 1, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 0, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(processedEventService, purchaseReviewService);
        }

        @Test
        @DisplayName("Legacy numeric order ID is resolved via findByIdAndDeletedFalse")
        void legacyNumericId_isResolved() {
            OrderEntity order = createOrder(99L, orderRef, ItemType.LIFE, 3, false);
            when(orderRepository.findByIdAndDeletedFalse(99L)).thenReturn(Optional.of(order));
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, 99L)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, "99");
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(true);

            handler.handleLifeCredited(envelope);

            verify(purchaseReviewService).markLifeCreditShortfall(order, 1, 3);
        }

        @Test
        @DisplayName("Duplicate event delivery with the same eventId is a no-op")
        void duplicateEvent_isNoOp() {
            OrderEntity order = createOrder(42L, orderRef, ItemType.LIFE, 3, false);
            when(orderRepository.findByOrderRef(orderRef)).thenReturn(Optional.of(order));

            LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                    studentId, courseId, 1, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, orderRef.toString());
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    EventEnvelope.of("LIFE_CREDITED", "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);
            when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), "LIFE_CREDITED")).thenReturn(false);

            handler.handleLifeCredited(envelope);

            verifyNoInteractions(purchaseReviewService);
        }

        @Test
        @DisplayName("Invalid envelope or event type is rejected without interactions")
        void invalidEnvelope_isIgnored() {
            handler.handleLifeCredited(null);
            handler.handleLifeCredited(EventEnvelope.of("WRONG_TYPE", "tema-08-accounting-service", null));

            verifyNoInteractions(orderRepository, processedEventService, purchaseReviewService);
        }
    }
}
