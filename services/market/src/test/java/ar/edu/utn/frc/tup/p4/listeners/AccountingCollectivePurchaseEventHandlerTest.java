package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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

import static org.assertj.core.api.Assertions.assertThat;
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
 * Unit tests for {@link AccountingCollectivePurchaseEventHandler} (US-9474
 * T02): the answer to the collective charge is resolved by
 * {@code order_id = goal_ref}, deduped and applied to the locked goal by its
 * status: {@link GoalSettlementService} when {@code SETTLING},
 * {@link GoalClosureService} when {@code FORFEITING} (US-9475).
 */
@ExtendWith(MockitoExtension.class)
class AccountingCollectivePurchaseEventHandlerTest {

    private static final String PRODUCER = "accounting-service";
    private static final Long GOAL_ID = 31L;
    private static final UUID GOAL_REF = UUID.fromString("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f");
    private static final String COURSE_ID = "COURSE_GOAL_9474";

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalSettlementService goalSettlementService;

    @Mock
    private GoalClosureService goalClosureService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingCollectivePurchaseEventHandler handler;

    private final GoalEntity goal = goalIn(GoalStatus.SETTLING);

    private static GoalEntity goalIn(GoalStatus status) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A).id(GOAL_ID).goalRef(GOAL_REF).courseId(COURSE_ID).status(status).build();
    }

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        handler = new AccountingCollectivePurchaseEventHandler(processedEventService, goalRepository,
                goalSettlementService, goalClosureService, new TransactionTemplate(transactionManager)
        );
    }

    private static EventEnvelope<CollectivePurchaseEventDto> eventWithoutOrganization(String eventType, String orderId,
            String courseId, String reason) {
        return EventEnvelope.of(eventType, PRODUCER,
                new CollectivePurchaseEventDto(null, orderId, courseId, reason, null, null, null));
    }

    private static EventEnvelope<CollectivePurchaseEventDto> envelope(String eventType, String orderId,
            String courseId, String reason) {
        return eventWithoutOrganization(eventType, orderId, courseId, reason).withOrganization(TestOrganizations.ORG_A);
    }

    private void goalIsFound() {
        when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.of(goal));
    }

    private void firstDelivery(EventEnvelope<?> envelope) {
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));
    }

    @Test
    @DisplayName("consumes: only the two collective charge answers")
    void consumes_shouldMatchOnlyTheCollectiveAnswers() {
        assertThat(AccountingCollectivePurchaseEventHandler.consumes("COLLECTIVE_PURCHASE_CONFIRMED")).isTrue();
        assertThat(AccountingCollectivePurchaseEventHandler.consumes("COLLECTIVE_PURCHASE_REJECTED")).isTrue();
        assertThat(AccountingCollectivePurchaseEventHandler.consumes("BALANCE_DEBITED")).isFalse();
        assertThat(AccountingCollectivePurchaseEventHandler.consumes(null)).isFalse();
    }

    @Test
    @DisplayName("COLLECTIVE_PURCHASE_CONFIRMED: dedupes and applies the confirmation to the locked goal")
    void confirmed_shouldApplyToTheLockedGoal() {
        EventEnvelope<CollectivePurchaseEventDto> envelope =
                envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null);
        goalIsFound();
        firstDelivery(envelope);

        handler.handle(envelope);

        verify(goalRepository).findByIdForUpdate(GOAL_ID);
        verify(goalSettlementService).onCollectiveChargeConfirmed(goal);
        verify(goalSettlementService, never()).onCollectiveChargeRejected(any(), any());
    }

    @Test
    @DisplayName("COLLECTIVE_PURCHASE_REJECTED: dedupes and applies the rejection with its reason")
    void rejected_shouldApplyWithItsReason() {
        EventEnvelope<CollectivePurchaseEventDto> envelope =
                envelope("COLLECTIVE_PURCHASE_REJECTED", GOAL_REF.toString(), COURSE_ID, "HOLD_SET_MISMATCH");
        goalIsFound();
        firstDelivery(envelope);

        handler.handle(envelope);

        verify(goalSettlementService).onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");
        verifyNoInteractions(goalClosureService);
    }

    @Test
    @DisplayName("A FORFEITING goal's answers go to the closing service (US-9475)")
    void forfeiting_shouldApplyThroughTheClosingService() {
        GoalEntity forfeiting = goalIn(GoalStatus.FORFEITING);
        EventEnvelope<CollectivePurchaseEventDto> confirmed =
                envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null);
        EventEnvelope<CollectivePurchaseEventDto> rejected =
                envelope("COLLECTIVE_PURCHASE_REJECTED", GOAL_REF.toString(), COURSE_ID, "STUDENT_UNENROLLED");
        when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.of(forfeiting));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(true);
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(forfeiting));

        handler.handle(confirmed);
        handler.handle(rejected);

        verify(goalClosureService).applyForfeitConfirmed(GOAL_REF);
        verify(goalClosureService).applyForfeitRejected(GOAL_REF, "STUDENT_UNENROLLED");
        verifyNoInteractions(goalSettlementService);
    }

    @Test
    @DisplayName("A goal neither SETTLING nor FORFEITING keeps the dedupe row and is left as is")
    void otherStatus_shouldBeLeftAlone() {
        GoalEntity funded = goalIn(GoalStatus.FUNDED);
        EventEnvelope<CollectivePurchaseEventDto> envelope =
                envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null);
        when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.of(funded));
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(true);
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(funded));

        handler.handle(envelope);

        verifyNoInteractions(goalSettlementService, goalClosureService);
    }

    @Test
    @DisplayName("A duplicate event_id changes nothing")
    void duplicate_shouldBeANoOp() {
        EventEnvelope<CollectivePurchaseEventDto> envelope =
                envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null);
        goalIsFound();
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())).thenReturn(false);

        handler.handle(envelope);

        verify(goalRepository, never()).findByIdForUpdate(any());
        verifyNoInteractions(goalSettlementService);
    }

    @Test
    @DisplayName("An unknown or malformed order_id is acked with no dedupe row")
    void unknownOrderId_shouldBeAckedWithoutDedupe() {
        when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.empty());

        handler.handle(envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null));
        handler.handle(envelope("COLLECTIVE_PURCHASE_CONFIRMED", "not-a-uuid", COURSE_ID, null));
        handler.handle(envelope("COLLECTIVE_PURCHASE_CONFIRMED", null, COURSE_ID, null));

        verifyNoInteractions(processedEventService, goalSettlementService);
    }

    @Test
    @DisplayName("An answer for the goal of another course is acked with no dedupe row")
    void otherCourse_shouldBeAckedWithoutDedupe() {
        goalIsFound();

        handler.handle(envelope("COLLECTIVE_PURCHASE_REJECTED", GOAL_REF.toString(), "OTHER", "X"));

        verifyNoInteractions(processedEventService, goalSettlementService);
    }

@Test
@DisplayName("An answer of organization A never reaches a goal of organization B")
void crossedOrganization_shouldBeRejectedWithoutEffects() {
    GoalEntity other = goalIn(GoalStatus.SETTLING);
    other.setOrganizationId(TestOrganizations.ORG_B);
    when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.of(other));

    assertThatThrownBy(() -> handler.handle(
            envelope("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null)))
            .isInstanceOf(MalformedEventException.class);

    verifyNoInteractions(processedEventService, goalSettlementService, goalClosureService);
    verify(goalRepository, never()).findByIdForUpdate(any());
}

@Test
@DisplayName("An answer without organization_id is retried even when its goal is known")
void eventWithoutOrganization_isRejectedWhenGoalIsKnown() {
    GoalEntity other = goalIn(GoalStatus.SETTLING);
    other.setOrganizationId(TestOrganizations.ORG_B);
    EventEnvelope<CollectivePurchaseEventDto> envelope =
            eventWithoutOrganization("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null);
    when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.of(other));

    assertThatThrownBy(() -> handler.handle(envelope)).isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, goalSettlementService, goalClosureService);
}

@Test
@DisplayName("A answer without organization_id that names no goal, or the goal of another course, is retried and dead-lettered")
void legacyEvent_shouldBeUnresolved_whenNoGoalMatches() {
    when(goalRepository.findByGoalRef(GOAL_REF)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> handler.handle(
            eventWithoutOrganization("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null)))
            .isInstanceOf(MissingOrganizationEventException.class);

    goalIsFound();
    assertThatThrownBy(() -> handler.handle(
            eventWithoutOrganization("COLLECTIVE_PURCHASE_REJECTED", GOAL_REF.toString(), "OTHER", "X")))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, goalSettlementService, goalClosureService);
}

@Test
@DisplayName("a answer without organization_id is rejected even when its goal is known")
void eventWithoutOrganization_isRejectedWhenGoalIsKnownInAnotherInstance() {
    AccountingCollectivePurchaseEventHandler late = new AccountingCollectivePurchaseEventHandler(
            processedEventService, goalRepository, goalSettlementService, goalClosureService,
            new TransactionTemplate(transactionManager));
    goalIsFound();

    assertThatThrownBy(() -> late.handle(
            eventWithoutOrganization("COLLECTIVE_PURCHASE_CONFIRMED", GOAL_REF.toString(), COURSE_ID, null)))
            .isInstanceOf(MissingOrganizationEventException.class);

    verifyNoInteractions(processedEventService, goalSettlementService, goalClosureService);
}

@Test
@DisplayName("A null envelope, another event type or a missing payload is ignored")
    void invalidEnvelope_shouldBeIgnored() {
        handler.handle(null);
        handler.handle(envelope("BALANCE_DEBITED", GOAL_REF.toString(), COURSE_ID, null));
        handler.handle(EventEnvelope.of("COLLECTIVE_PURCHASE_CONFIRMED", PRODUCER, null));

        verifyNoInteractions(goalRepository, processedEventService, goalSettlementService);
    }
}
