package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.ItemCreditOwnerResolverImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;

/**
 * Unit tests for {@link AccountingItemCreditFailedEventHandler} (US-7697 T05; goal contributions, US-9474 T04),
 * over the real {@link ItemCreditOwnerResolverImpl}.
 */
@ExtendWith(MockitoExtension.class)
class AccountingItemCreditFailedEventHandlerTest {

    private static final String PRODUCER = "tema-08-accounting-service";
    private static final Long ORDER_ID = 42L;
    private static final UUID ORDER_REF = UUID.fromString("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String REASON = "INVENTORY_CAPACITY_EXCEEDED";

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @Mock
    private OrderItemProvisionService orderItemProvisionService;

    @Mock
    private GoalItemDeliveryEventHandler goalItemDeliveryEventHandler;

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private AuctionBidRepository auctionBidRepository;

    @Mock
    private AuctionWinnerSettlementAnswerHandler auctionWinnerSettlementAnswerHandler;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingItemCreditFailedEventHandler handler;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        handler = new AccountingItemCreditFailedEventHandler(
                processedEventService,
                new ItemCreditOwnerResolverImpl(orderRepository, goalContributionRepository, auctionRepository,
                        auctionBidRepository),
                orderItemProvisionService,
                goalItemDeliveryEventHandler,
                auctionWinnerSettlementAnswerHandler,
                transactionTemplate
        );
    }

    @Test
    @DisplayName("handle: resolves the student's goal contribution by goal_ref and applies the failure to it")
    void handle_shouldApplyGoalCreditFailure_whenSourceReferenceIsAGoalRef() {
        UUID goalRef = UUID.randomUUID();
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(goalRef.toString());
        when(orderRepository.findByOrderRef(goalRef)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByGoalRefAndStudentId(goalRef, STUDENT_ID))
                .thenReturn(Optional.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).studentId(STUDENT_ID).build()));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(goalItemDeliveryEventHandler).applyItemCreditFailed(7L, REASON);
        verifyNoInteractions(orderItemProvisionService);
    }

    @Test
    @DisplayName("handle: the auction id with the winner's student fails the auction's item credit, and no other owner")
    void handle_shouldApplyAuctionCreditFailure_whenSourceReferenceIsAnAuctionTheStudentWon() {
        UUID auctionId = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(auctionId.toString());
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "winnerBidId", 55L);
        ReflectionTestUtils.setField(auction, "id", auctionId);
        auction.setOrganizationId(ORG_A);
        AuctionBidEntity winnerBid = mock(AuctionBidEntity.class);
        when(winnerBid.getStudentId()).thenReturn(STUDENT_ID);
        when(auctionRepository.findById(auctionId)).thenReturn(Optional.of(auction));
        when(auctionBidRepository.findById(55L)).thenReturn(Optional.of(winnerBid));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(auctionWinnerSettlementAnswerHandler).applyItemCreditFailed(ORG_A, auctionId, 55L, envelope.eventId(), REASON);
        verifyNoInteractions(orderItemProvisionService, goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: the auction id with another bidder's student is acked without a dedupe row")
    void handle_shouldAckWithoutDedupe_whenTheStudentDidNotWinTheAuction() {
        UUID auctionId = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(auctionId.toString());
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "winnerBidId", 55L);
        ReflectionTestUtils.setField(auction, "id", auctionId);
        auction.setOrganizationId(ORG_A);
        AuctionBidEntity winnerBid = mock(AuctionBidEntity.class);
        when(winnerBid.getStudentId()).thenReturn("another-student");
        when(auctionRepository.findById(auctionId)).thenReturn(Optional.of(auction));
        when(auctionBidRepository.findById(55L)).thenReturn(Optional.of(winnerBid));

        handler.handle(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoInteractions(auctionWinnerSettlementAnswerHandler, orderItemProvisionService,
                goalItemDeliveryEventHandler);
    }

    @Test
    @DisplayName("handle: a goal_ref with no contribution of the student is acked without a dedupe row")
    void handle_shouldNoOp_whenGoalContributionNotFound() {
        UUID goalRef = UUID.randomUUID();
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(goalRef.toString());
        when(orderRepository.findByOrderRef(goalRef)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByGoalRefAndStudentId(goalRef, STUDENT_ID)).thenReturn(Optional.empty());

        handler.handle(envelope);

        verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
    }

private OrderEntity order(UUID organization) {
    return OrderEntity.builder().organizationId(organization).id(ORDER_ID).orderRef(ORDER_REF).build();
}

@Test
@DisplayName("handle: a credit failure of organization A never reaches the order of organization B")
void handle_shouldRejectWithoutEffects_whenTheOrderBelongsToAnotherOrganization() {
    when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order(TestOrganizations.ORG_B)));

    assertThatThrownBy(() -> handler.handle(buildEnvelope(ORDER_REF.toString())))
            .isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: a credit failure of organization A never reaches the contribution of organization B")
void handle_shouldRejectWithoutEffects_whenTheContributionBelongsToAnotherOrganization() {
    UUID goalRef = UUID.randomUUID();
    when(orderRepository.findByOrderRef(goalRef)).thenReturn(Optional.empty());
    when(goalContributionRepository.findByGoalRefAndStudentId(goalRef, STUDENT_ID)).thenReturn(Optional.of(
            GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_B).id(7L).build()));

    assertThatThrownBy(() -> handler.handle(buildEnvelope(goalRef.toString())))
            .isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: a credit failure without organization_id is retried even when its order is known")
void handle_shouldRejectEventWithoutOrganization_whenItsOrderIsKnown() {
    EventEnvelope<ItemCreditFailedPayloadDto> envelope = eventWithoutOrganization(ORDER_REF.toString());
    when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order(TestOrganizations.ORG_B)));

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: a credit without organization_id failure that resolves to no owner is retried and dead-lettered")
void handle_shouldBeUnresolved_whenAOrganizationEventHasNoOwner() {
    UUID goalRef = UUID.randomUUID();
    when(orderRepository.findByOrderRef(goalRef)).thenReturn(Optional.empty());
    when(goalContributionRepository.findByGoalRefAndStudentId(goalRef, STUDENT_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> handler.handle(eventWithoutOrganization(goalRef.toString())))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

@Test
@DisplayName("handle: a credit without organization_id failure is rejected even when its order is known")
void handle_shouldRejectEventWithoutOrganization_whenItsOrderIsKnownInAnotherInstance() {
    AccountingItemCreditFailedEventHandler late = new AccountingItemCreditFailedEventHandler(
            processedEventService, new ItemCreditOwnerResolverImpl(orderRepository, goalContributionRepository,
                    auctionRepository, auctionBidRepository),
            orderItemProvisionService, goalItemDeliveryEventHandler, auctionWinnerSettlementAnswerHandler,
            new TransactionTemplate(transactionManager));
    when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order(TestOrganizations.ORG_A)));

    assertThatThrownBy(() -> late.handle(eventWithoutOrganization(ORDER_REF.toString())))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, orderItemProvisionService, goalItemDeliveryEventHandler);
}

private EventEnvelope<ItemCreditFailedPayloadDto> buildEnvelope(String sourceReferenceId) {
    return eventWithoutOrganization(sourceReferenceId).withOrganization(TestOrganizations.ORG_A);
}

private EventEnvelope<ItemCreditFailedPayloadDto> eventWithoutOrganization(String sourceReferenceId) {
        ItemCreditFailedPayloadDto payload = new ItemCreditFailedPayloadDto(
                STUDENT_ID, COURSE_ID, sourceReferenceId, REASON, "Capacity exceeded");
        return EventEnvelope.of(AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED,
                PRODUCER, payload);
    }

    @Test
    @DisplayName("handle: resolves order by UUID orderRef, records dedupe row and applies credit failure")
    void handle_shouldApplyCreditFailure_whenOrderResolvedByUuid() {
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .deleted(false)
                .build();

        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService).applyItemCreditFailed(ORDER_ID, REASON);
    }

    @Test
    @DisplayName("handle: resolves order by numeric fallback when sourceReferenceId is not UUID")
    void handle_shouldApplyCreditFailure_whenOrderResolvedByNumericFallback() {
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(String.valueOf(ORDER_ID));
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .deleted(false)
                .build();

        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService).applyItemCreditFailed(ORDER_ID, REASON);
    }

    @Test
    @DisplayName("handle: ignores duplicate event when dedupe returns false")
    void handle_shouldNoOp_whenEventIsDuplicate() {
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .deleted(false)
                .build();

        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(false);

        handler.handle(envelope);

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        verify(orderItemProvisionService, never()).applyItemCreditFailed(any(), any());
    }

    @Test
    @DisplayName("handle: ignores unknown order without writing dedupe row")
    void handle_shouldNoOp_whenOrderNotFound() {
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.empty());

        handler.handle(envelope);

        verifyNoInteractions(processedEventService);
        verifyNoInteractions(orderItemProvisionService);
    }

    @Test
    @DisplayName("handle: ignores soft-deleted order without writing dedupe row")
    void handle_shouldNoOp_whenOrderIsSoftDeleted() {
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = buildEnvelope(ORDER_REF.toString());
        OrderEntity softDeleted = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .deleted(true)
                .build();

        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(softDeleted));

        handler.handle(envelope);

        verifyNoInteractions(processedEventService);
        verifyNoInteractions(orderItemProvisionService);
    }

    @Test
    @DisplayName("handle: ignores invalid or null envelope")
    void handle_shouldNoOp_whenEnvelopeIsInvalid() {
        handler.handle(null);
        verifyNoInteractions(orderRepository, processedEventService, orderItemProvisionService);
    }
}
