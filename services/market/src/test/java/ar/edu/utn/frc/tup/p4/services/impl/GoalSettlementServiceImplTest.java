package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalSettlementServiceImpl} (US-9474 T01; DEC-029
 * D17, D18): a locked {@code OPEN} goal whose confirmed amount equals its
 * target moves to {@code SETTLING} and writes the collective charge, and any
 * other goal is left alone. Applies Accounting's answer to that charge
 * (US-9474 T02): confirmed, the goal is funded; rejected, it is recalculated
 * and retried up to {@code settlement-max-attempts}, reopened or failed
 * through {@link GoalClosureService}. A funded goal, with an item or an
 * external benefit, is announced once (US-9474 T05; D10, D26).
 */
@ExtendWith(MockitoExtension.class)
class GoalSettlementServiceImplTest {

    private static final Long GOAL_ID = 31L;
    private static final UUID GOAL_REF = UUID.fromString("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f");
    private static final String COURSE_ID = "COURSE_GOAL_9474";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 10, 10, 0);
    private static final LocalDateTime OPEN_UNTIL = LocalDateTime.of(2026, 11, 20, 10, 0);
    private static final LocalDateTime CLOSED_AT = LocalDateTime.of(2026, 11, 5, 10, 0);

    @Mock
    private GoalContributionRepository contributionRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private GoalClosureService closureService;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private GoalItemDeliveryDispatcher itemDeliveryDispatcher;

    @Mock
    private GoalNotificationPublisher notificationPublisher;

    @Mock
    private ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher resourceChangedPublisher;

    private GoalSettlementServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        service = new GoalSettlementServiceImpl(contributionRepository, bankHoldClient, closureService,
                outboxEventRepository, new GoalProperties(), itemDeliveryDispatcher, notificationPublisher, clock,
                new GoalContributorsResourceSignal(resourceChangedPublisher));
    }

    private static GoalEntity goal(GoalStatus status, long target, long confirmed) {
        return goal(status, target, confirmed, OPEN_UNTIL);
    }

    private static GoalEntity goal(GoalStatus status, long target, long confirmed, LocalDateTime closesAt) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .goalRef(GOAL_REF)
                .courseId(COURSE_ID)
                .professorId("PROF_9474")
                .title("Meta colectiva a liquidar")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(BigDecimal.valueOf(target))
                .committedAmount(BigDecimal.valueOf(confirmed))
                .confirmedAmount(BigDecimal.valueOf(confirmed))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .build();
    }

    private static GoalContributionEntity held(long id, String holdId, long amount) {
        return held(id, holdId, amount, GoalItemDeliveryStatus.PENDING);
    }

    private static GoalContributionEntity held(long id, String holdId, long amount,
                                               GoalItemDeliveryStatus itemStatus) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalId(GOAL_ID)
                .studentId("student-" + id)
                .holdId(holdId)
                .status(GoalContributionStatus.HELD)
                .itemStatus(itemStatus)
                .confirmedAmount(BigDecimal.valueOf(amount))
                .pendingAmount(BigDecimal.ZERO)
                .build();
    }

    @Test
    @DisplayName("An OPEN goal whose confirmed amount equals the target moves to SETTLING and writes the "
            + "collective charge with every held hold, routed as a GOAL keyed course_id:order_id")
    void reachedGoal_shouldStartSettlingAndWriteTheCollectiveCharge() {
        GoalEntity goal = goal(GoalStatus.OPEN, 1200, 1200);
        when(contributionRepository.findByGoalIdAndStatus(GOAL_ID, GoalContributionStatus.HELD))
                .thenReturn(List.of(held(2L, "hld-b", 400), held(1L, "hld-a", 800)));

        service.onTargetReached(goal);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.SETTLING);
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> request =
                ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
        verify(bankHoldClient).confirmCollectivePurchase(routing.capture(), request.capture());
        assertThat(routing.getValue().aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(routing.getValue().aggregateId()).isEqualTo(GOAL_ID);
        assertThat(routing.getValue().messageKey()).isEqualTo(COURSE_ID + ":" + GOAL_REF);
        assertThat(request.getValue().orderId()).isEqualTo(GOAL_REF.toString());
        assertThat(request.getValue().courseId()).isEqualTo(COURSE_ID);
        assertThat(request.getValue().expectedHoldIds()).containsExactly("hld-a", "hld-b");
        assertThat(request.getValue().expectedTotalAmount()).isEqualByComparingTo("1200");
        assertThat(request.getValue().settlement()).isEqualTo(GoalSettlementType.GOAL_REACHED);
    }

    @Test
    @DisplayName("An OPEN goal below its target is left OPEN and no command is written")
    void goalBelowTarget_shouldBeLeftAlone() {
        GoalEntity goal = goal(GoalStatus.OPEN, 1200, 800);

        service.onTargetReached(goal);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        verifyNoInteractions(bankHoldClient, contributionRepository);
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("A goal that is not OPEN keeps its status and no command is written, without an error")
    void goalNotOpen_shouldBeLeftAlone(GoalStatus status) {
        GoalEntity goal = goal(status, 1200, 1200);

        service.onTargetReached(goal);

        assertThat(goal.getStatus()).isEqualTo(status);
        verifyNoInteractions(bankHoldClient, contributionRepository);
    }

    @Test
    @DisplayName("A null goal is refused")
    void nullGoal_shouldBeRefused() {
        assertThatThrownBy(() -> service.onTargetReached(null)).isInstanceOf(NullPointerException.class);
    }


    // ---- answers to the collective charge (US-9474 T02) ----

    private void heldAre(GoalContributionEntity... contributions) {
        when(contributionRepository.findByGoalIdAndStatus(GOAL_ID, GoalContributionStatus.HELD))
                .thenReturn(List.of(contributions));
    }

    @Test
    @DisplayName("COLLECTIVE_PURCHASE_CONFIRMED charges every held contribution and funds the goal")
    void confirmed_shouldChargeEveryHeldContributionAndFundTheGoal() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        GoalContributionEntity first = held(1L, "hld-a", 800);
        GoalContributionEntity second = held(2L, "hld-b", 400);
        heldAre(first, second);

        service.onCollectiveChargeConfirmed(goal);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.FUNDED);
        assertThat(first.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
        assertThat(second.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
        verifyNoInteractions(bankHoldClient, closureService);
        verify(resourceChangedPublisher).publish(goal.getOrganizationId(), goal.getCourseId(), GOAL_ID,
                ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto.forCourseStaff(
                        "market.goal-contributors", goal.getCourseId(), "goal_id", GOAL_ID));
    }

    @Test
    @DisplayName("tpi-market#445: a collective charge with no held contribution sends no contributors signal")
    void confirmedWithoutHeldContributions_shouldNotSignal() {
        heldAre();

        service.onCollectiveChargeConfirmed(goal(GoalStatus.SETTLING, 1200, 1200));

        verifyNoInteractions(resourceChangedPublisher);
    }

    @Test
    @DisplayName("A funded goal with an item is announced after its item was dispatched (US-9474 T05)")
    void confirmedItemGoal_shouldBeAnnouncedAfterTheDelivery() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        GoalContributionEntity first = held(1L, "hld-a", 800);
        GoalContributionEntity second = held(2L, "hld-b", 400);
        heldAre(first, second);

        service.onCollectiveChargeConfirmed(goal);

        InOrder order = inOrder(itemDeliveryDispatcher, notificationPublisher);
        order.verify(itemDeliveryDispatcher).dispatch(goal, List.of(first, second), NOW);
        order.verify(notificationPublisher).goalFunded(goal);
    }

    @Test
    @DisplayName("A funded goal with an item delivers it to every charged contributor, after funding (US-9474 T03)")
    void confirmedItemGoal_shouldDeliverTheItemAfterFunding() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        GoalContributionEntity first = held(1L, "hld-a", 800);
        GoalContributionEntity second = held(2L, "hld-b", 400);
        heldAre(first, second);
        doAnswer(invocation -> {
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.FUNDED);
            assertThat(first.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            return null;
        }).when(itemDeliveryDispatcher).dispatch(any(), any(), any());

        service.onCollectiveChargeConfirmed(goal);

        verify(itemDeliveryDispatcher).dispatch(goal, List.of(first, second), NOW);
    }

    @Test
    @DisplayName("A funded goal with an external benefit sends no item (US-9474 T03)")
    void confirmedExternalGoal_shouldSendNoItem() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.setBenefitType(GoalBenefitType.EXTERNAL);
        heldAre(held(1L, "hld-a", 1200));

        service.onCollectiveChargeConfirmed(goal);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.FUNDED);
        verifyNoInteractions(itemDeliveryDispatcher);
    }

    @Test
    @DisplayName("A funded goal with an external benefit keeps its contributions NOT_APPLICABLE and is announced "
            + "with them once, already FUNDED and CHARGED (US-9474 T05, D10)")
    void confirmedExternalGoal_shouldBeAnnouncedWithItsChargedContributions() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.setBenefitType(GoalBenefitType.EXTERNAL);
        GoalContributionEntity first = held(1L, "hld-a", 800, GoalItemDeliveryStatus.NOT_APPLICABLE);
        GoalContributionEntity second = held(2L, "hld-b", 400, GoalItemDeliveryStatus.NOT_APPLICABLE);
        heldAre(first, second);
        doAnswer(invocation -> {
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.FUNDED);
            assertThat(first.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            assertThat(second.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            return null;
        }).when(notificationPublisher).goalFunded(any());

        service.onCollectiveChargeConfirmed(goal);

        verify(notificationPublisher).goalFunded(goal);
        assertThat(first.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.NOT_APPLICABLE);
        assertThat(second.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.NOT_APPLICABLE);
        verifyNoInteractions(itemDeliveryDispatcher, bankHoldClient, closureService);
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "SETTLING", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("An answer for a goal that is not SETTLING changes nothing, without an error")
    void answerForGoalNotSettling_shouldBeLeftAlone(GoalStatus status) {
        GoalEntity confirmed = goal(status, 1200, 1200);
        GoalEntity rejected = goal(status, 1200, 1200);

        service.onCollectiveChargeConfirmed(confirmed);
        service.onCollectiveChargeRejected(rejected, "HOLD_SET_MISMATCH");

        assertThat(confirmed.getStatus()).isEqualTo(status);
        assertThat(rejected.getStatus()).isEqualTo(status);
        verifyNoInteractions(contributionRepository, bankHoldClient, closureService, itemDeliveryDispatcher,
                notificationPublisher, resourceChangedPublisher);
    }

    @Test
    @DisplayName("A rejected charge of a goal of an archived course cancels it without retrying or reopening (US-9476 D24)")
    void rejectedWithCancelPending_shouldCancelTheGoal() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.markCancelPending();
        heldAre();

        service.onCollectiveChargeRejected(goal, "INSUFFICIENT_BALANCE");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.CANCELLED);
        verify(notificationPublisher).goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);
        verifyNoInteractions(bankHoldClient, closureService);
    }

    @Test
    @DisplayName("A rejected charge of a goal of an archived course releases every held contribution (issue #357)")
    void rejectedWithCancelPending_shouldReleaseEveryHeldContribution() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.markCancelPending();
        heldAre(held(1L, "hld-a", 800), held(2L, "hld-b", 400));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.CANCELLED);
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient, times(2)).releaseHold(routing.capture(), request.capture());
        assertThat(request.getAllValues()).extracting(BankHoldReleaseRequestDto::holdId)
                .containsExactly("hld-a", "hld-b");
        assertThat(request.getAllValues()).extracting(BankHoldReleaseRequestDto::releaseReason)
                .containsOnly(BankHoldReleaseReason.COLLECTIVE_CANCELLED);
        assertThat(routing.getAllValues()).extracting(SagaRouting::aggregateType)
                .containsOnly(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(routing.getAllValues()).extracting(SagaRouting::aggregateId).containsExactly(1L, 2L);
        assertThat(routing.getAllValues()).extracting(SagaRouting::messageKey)
                .containsOnly(COURSE_ID + ":" + goal.bankOrderId());
        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any());
        verifyNoInteractions(closureService);
    }

    @Test
    @DisplayName("A rejected charge of a goal of an archived course releases before announcing the cancellation")
    void rejectedWithCancelPending_shouldReleaseBeforeNotifying() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.markCancelPending();
        heldAre(held(1L, "hld-a", 1200));

        service.onCollectiveChargeRejected(goal, "INSUFFICIENT_BALANCE");

        InOrder order = inOrder(bankHoldClient, notificationPublisher);
        order.verify(bankHoldClient).releaseHold(any(), any());
        order.verify(notificationPublisher).goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);
    }

    @Test
    @DisplayName("A rejected charge of a goal of an archived course skips contributions without a hold id")
    void rejectedWithCancelPending_shouldSkipContributionsWithoutHoldId() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        goal.markCancelPending();
        heldAre(held(1L, null, 600), held(2L, "  ", 300), held(3L, "hld-c", 300));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(), request.capture());
        assertThat(request.getValue().holdId()).isEqualTo("hld-c");
    }

    @Test
    @DisplayName("A rejected charge before closing recalculates with the held contributions and reopens the goal")
    void rejectedBeforeClosing_shouldRecalculateAndReopen() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        heldAre(held(1L, "hld-a", 800));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo("800");
        assertThat(goal.getCommittedAmount()).isEqualByComparingTo("800");
        assertThat(goal.getContributorsCount()).isEqualTo(1);
        assertThat(goal.getTargetAmount()).isEqualByComparingTo("1200");
        verifyNoInteractions(bankHoldClient, closureService, notificationPublisher);
    }

    @Test
    @DisplayName("A rejected charge after closing with REFUND hands the recalculated goal to failWithRefund")
    void rejectedAfterClosing_shouldFailWithRefund() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200, CLOSED_AT);
        heldAre(held(1L, "hld-a", 800));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo("800");
        verify(closureService).failWithRefund(goal);
        verify(closureService, never()).failWithForfeit(any());
        verifyNoInteractions(bankHoldClient, notificationPublisher);
    }

    @Test
    @DisplayName("A rejected charge after closing with FORFEIT hands the SETTLING goal to failWithForfeit (US-9475)")
    void rejectedAfterClosing_shouldFailWithForfeit() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200, CLOSED_AT);
        goal.setOnFailure(GoalFailurePolicy.FORFEIT);
        heldAre(held(1L, "hld-a", 800));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.SETTLING);
        verify(closureService).failWithForfeit(goal);
        verify(closureService, never()).failWithRefund(any());
    }

    @Test
    @DisplayName("A transient rejection once settlement-max-attempts charges were written stops retrying: the goal "
            + "reopens before closing and fails after it")
    void transientRejectionAtTheCap_shouldStopRetrying() {
        List<OutboxEventEntity> threeCharges = List.of(new OutboxEventEntity(), new OutboxEventEntity(),
                new OutboxEventEntity());
        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(OutboxEventEntity.AGGREGATE_GOAL,
                GOAL_ID, "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED")).thenReturn(threeCharges);
        GoalEntity open = goal(GoalStatus.SETTLING, 1200, 1200);
        GoalEntity closed = goal(GoalStatus.SETTLING, 1200, 1200, CLOSED_AT);
        heldAre(held(1L, "hld-a", 1200));

        service.onCollectiveChargeRejected(open, "INSUFFICIENT_BALANCE");
        service.onCollectiveChargeRejected(closed, "INSUFFICIENT_BALANCE");

        assertThat(open.getStatus()).isEqualTo(GoalStatus.OPEN);
        verify(closureService).failWithRefund(closed);
        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any());
    }

    @Test
    @DisplayName("A transient rejection with the holds still at the target retries the charge and stays SETTLING, "
            + "even after closing (D9)")
    void transientRejection_shouldRetryTheCharge() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200, CLOSED_AT);
        heldAre(held(2L, "hld-b", 400), held(1L, "hld-a", 800));

        service.onCollectiveChargeRejected(goal, "INSUFFICIENT_BALANCE");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.SETTLING);
        ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> request =
                ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
        verify(bankHoldClient).confirmCollectivePurchase(any(SagaRouting.class), request.capture());
        assertThat(request.getValue().expectedHoldIds()).containsExactly("hld-a", "hld-b");
        assertThat(request.getValue().expectedTotalAmount()).isEqualByComparingTo("1200");
        assertThat(request.getValue().settlement()).isEqualTo(GoalSettlementType.GOAL_REACHED);
        verifyNoInteractions(closureService, notificationPublisher);
    }

    @Test
    @DisplayName("HOLD_SET_MISMATCH never retries, even when the held contributions still reach the target")
    void holdSetMismatchAtTarget_shouldReopenWithoutRetrying() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        heldAre(held(1L, "hld-a", 800), held(2L, "hld-b", 400));

        service.onCollectiveChargeRejected(goal, "HOLD_SET_MISMATCH");

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo("1200");
        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any());
    }

    @Test
    @DisplayName("A rejection that leaves no held contribution zeroes the amounts")
    void rejectedWithNothingHeld_shouldZeroTheAmounts() {
        GoalEntity goal = goal(GoalStatus.SETTLING, 1200, 1200);
        heldAre();

        service.onCollectiveChargeRejected(goal, null);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo("0");
        assertThat(goal.getContributorsCount()).isZero();
    }

    @Test
    @DisplayName("The answers refuse a null goal")
    void answers_shouldRefuseANullGoal() {
        assertThatThrownBy(() -> service.onCollectiveChargeConfirmed(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.onCollectiveChargeRejected(null, "X"))
                .isInstanceOf(NullPointerException.class);
    }
}
