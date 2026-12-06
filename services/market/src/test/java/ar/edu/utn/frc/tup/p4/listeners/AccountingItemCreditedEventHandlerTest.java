package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemCreditOwnerResolver;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;

/**
 * Unit tests for {@link AccountingItemCreditedEventHandler} (DEC-009, US-5193 T06;
 * US-9472 T04 part b): the credited item is applied to the owner the source
 * reference resolves to, an order or a goal contribution. The lookup itself is
 * covered by {@code ItemCreditOwnerResolverImplTest}.
 */
@ExtendWith(MockitoExtension.class)
class AccountingItemCreditedEventHandlerTest {

    private static final String PRODUCER = "accounting-service";
    private static final Long ORDER_ID = 42L;
    private static final Long CONTRIBUTION_ID = 7L;
    private static final UUID ORDER_REF = UUID.fromString("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
    private static final UUID GOAL_REF = UUID.fromString("0b7e9a52-4f1d-4c3e-9a6b-2d8f1e0c7a35");
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ITEM_INSTANCE_ID = "item-inst-123";

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private ItemCreditOwnerResolver itemCreditOwnerResolver;

    @Mock
    private OrderItemProvisionService orderItemProvisionService;

    @Mock
    private GoalItemDeliveryEventHandler goalItemDeliveryEventHandler;

    @Mock
    private AuctionWinnerSettlementAnswerHandler auctionWinnerSettlementAnswerHandler;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingItemCreditedEventHandler handler;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        handler = new AccountingItemCreditedEventHandler(
                processedEventService,
                itemCreditOwnerResolver,
                orderItemProvisionService,
                goalItemDeliveryEventHandler,
                auctionWinnerSettlementAnswerHandler,
                transactionTemplate
        );
    }

    private EventEnvelope<ItemCreditedPayloadDto> eventWithoutOrganization(String sourceReferenceId) {
        ItemCreditedPayloadDto payload = new ItemCreditedPayloadDto(
                STUDENT_ID, COURSE_ID, ITEM_INSTANCE_ID, "Escudo Protector",
                ItemType.SHIELD, sourceReferenceId);
        return EventEnvelope.of(AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                PRODUCER, payload);
    }

    private EventEnvelope<ItemCreditedPayloadDto> buildEnvelope(String sourceReferenceId) {
        return eventWithoutOrganization(sourceReferenceId).withOrganization(ORG_A);
    }

    private void resolvesTo(String sourceReferenceId, ItemCreditOwnerResolver.ItemCreditOwner owner) {
        when(itemCreditOwnerResolver.resolve(sourceReferenceId, STUDENT_ID)).thenReturn(Optional.ofNullable(owner));
    }

    @Test
    @DisplayName("handle: resolves order by UUID orderRef, records dedupe row and applies the item credit")
    void handle_shouldApplyItemCredited_whenOrderResolvedByUuid() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService).applyItemCredited(ORDER_ID);
        verifyNoInteractions(goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: an auction winner is credited through the auction settlement, with the answer's event id")
    void handle_shouldApplyAuctionItemCredited_whenOwnerIsTheAuctionWinner() {
        UUID auctionId = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(auctionId.toString());
        resolvesTo(auctionId.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.AuctionWinner(auctionId, 55L, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(auctionWinnerSettlementAnswerHandler).applyItemCredited(ORG_A, auctionId, 55L, envelope.eventId());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: a duplicated auction ITEM_CREDITED is a no-op")
    void handle_shouldNotApplyAuctionItemCredited_whenDuplicated() {
        UUID auctionId = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(auctionId.toString());
        resolvesTo(auctionId.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.AuctionWinner(auctionId, 55L, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(false);

        handler.handle(envelope);

        verifyNoInteractions(auctionWinnerSettlementAnswerHandler);
    }

    @Test
    @DisplayName("handle: resolves order by numeric id fallback when sourceReferenceId is not a UUID")
    void handle_shouldApplyItemCredited_whenOrderResolvedByNumericId() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(String.valueOf(ORDER_ID));
        resolvesTo(String.valueOf(ORDER_ID), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService).applyItemCredited(ORDER_ID);
        verifyNoInteractions(goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: acks without dedupe row when sourceReferenceId resolves to no owner")
    void handle_shouldAckWithoutDedupe_whenOrderNotFound() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope("non-existent-order-id");
        resolvesTo("non-existent-order-id", null);

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: acks without dedupe row when the order found by UUID is soft-deleted (no owner)")
    void handle_shouldAckWithoutDedupe_whenOrderIsSoftDeleted() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        resolvesTo(ORDER_REF.toString(), null);

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: ignores redelivery with the same eventId (deduplication check returns false)")
    void handle_shouldNoOp_whenDuplicateEventId() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(false);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

@Test
@DisplayName("handle: an item credit of organization A never reaches the order of organization B")
void handle_shouldRejectWithoutEffects_whenTheOrderBelongsToAnotherOrganization() {
    EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
    resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_B));

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: an item credit of organization A never reaches the contribution of organization B")
void handle_shouldRejectWithoutEffects_whenTheContributionBelongsToAnotherOrganization() {
    EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(GOAL_REF.toString());
    resolvesTo(GOAL_REF.toString(),
            new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(CONTRIBUTION_ID, ORG_B));

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: an item credit without organization_id is retried even when its order is known")
void handle_shouldRejectEventWithoutOrganization_whenItsOrderIsKnown() {
    EventEnvelope<ItemCreditedPayloadDto> envelope = eventWithoutOrganization(ORDER_REF.toString());
    resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_B));

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: a item credit without organization_id that resolves to no owner is retried and dead-lettered")
void handle_shouldBeUnresolved_whenAOrganizationEventHasNoOwner() {
    EventEnvelope<ItemCreditedPayloadDto> envelope = eventWithoutOrganization("non-existent-order-id");
    resolvesTo("non-existent-order-id", null);

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: an item credit without organization_id is rejected even when its order is known")
void handle_shouldRejectEventWithoutOrganization_whenItsOrderIsKnownInAnotherInstance() {
    AccountingItemCreditedEventHandler late = new AccountingItemCreditedEventHandler(processedEventService,
            itemCreditOwnerResolver, orderItemProvisionService, goalItemDeliveryEventHandler,
            auctionWinnerSettlementAnswerHandler, new TransactionTemplate(transactionManager)
        );
    resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_A));

    assertThatThrownBy(() -> late.handle(eventWithoutOrganization(ORDER_REF.toString())))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: ignores invalid envelope, null envelope, or unhandled eventType")
    void handle_shouldIgnoreInvalidEnvelope() {
        handler.handle(null);

        EventEnvelope<ItemCreditedPayloadDto> wrongType = EventEnvelope.of("OTHER_EVENT", PRODUCER,
                new ItemCreditedPayloadDto(STUDENT_ID, COURSE_ID, ITEM_INSTANCE_ID, "Item", ItemType.LIFE, "1"));
        handler.handle(wrongType);

        EventEnvelope<ItemCreditedPayloadDto> nullPayload = EventEnvelope.of(
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED, PRODUCER, null);
        handler.handle(nullPayload);

        verifyNoInteractions(itemCreditOwnerResolver);
        verifyNoInteractions(processedEventService);
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: acks without dedupe row when sourceReferenceId is null")
    void handle_shouldAckWithoutDedupe_whenSourceReferenceIdIsNull() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(null);
        resolvesTo(null, null);

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: acks without dedupe row when sourceReferenceId is blank")
    void handle_shouldAckWithoutDedupe_whenSourceReferenceIdIsBlank() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope("   ");
        resolvesTo("   ", null);

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: acks without dedupe row when numeric sourceReferenceId order is not found")
    void handle_shouldAckWithoutDedupe_whenNumericOrderNotFound() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope("999999");
        resolvesTo("999999", null);

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: propagates exception and rolls back transaction when seam call fails")
    void handle_shouldPropagateException_whenProvisionServiceFails_toRollbackTransaction() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        resolvesTo(ORDER_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.Order(ORDER_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);
        doThrow(new RuntimeException("Simulated seam failure"))
                .when(orderItemProvisionService).applyItemCredited(ORDER_ID);

        assertThatThrownBy(() -> handler.handle(envelope))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Simulated seam failure");

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService).applyItemCredited(ORDER_ID);
        // The dedupe row and the seam call share one transaction: it must roll back, never commit.
        verify(transactionManager).rollback(any(TransactionStatus.class));
        verify(transactionManager, never()).commit(any(TransactionStatus.class));
    }

    @Test
    @DisplayName("handle: a goal contribution's credited item reaches the goal delivery port, never the order seam")
    void handle_shouldApplyGoalItemCredited_whenGoalContributionResolved() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(GOAL_REF.toString());
        resolvesTo(GOAL_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(CONTRIBUTION_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(goalItemDeliveryEventHandler).applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);
        verifyNoInteractions(orderItemProvisionService);
    }

    @Test
    @DisplayName("handle: a redelivered credited item of a goal contribution does not reach the goal delivery port")
    void handle_shouldNoOp_whenDuplicateGoalContributionEvent() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(GOAL_REF.toString());
        resolvesTo(GOAL_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(CONTRIBUTION_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(false);

        handler.handle(envelope);

        verifyNoInteractions(goalItemDeliveryEventHandler, orderItemProvisionService);
    }

    @Test
    @DisplayName("handle: a goal delivery port failure propagates and rolls back the dedupe row")
    void handle_shouldPropagateException_whenGoalDeliveryPortFails_toRollbackTransaction() {
        EventEnvelope<ItemCreditedPayloadDto> envelope = buildEnvelope(GOAL_REF.toString());
        resolvesTo(GOAL_REF.toString(), new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(CONTRIBUTION_ID, ORG_A));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);
        doThrow(new RuntimeException("Simulated goal port failure"))
                .when(goalItemDeliveryEventHandler).applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);

        assertThatThrownBy(() -> handler.handle(envelope))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Simulated goal port failure");

        verify(transactionManager).rollback(any(TransactionStatus.class));
        verify(transactionManager, never()).commit(any(TransactionStatus.class));
        verifyNoInteractions(orderItemProvisionService);
    }
}
