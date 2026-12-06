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
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalClosureServiceImpl} (US-9475 T01, Taiga task #9541).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GoalClosureServiceImpl: scheduled closure and single-instance isolation")
class GoalClosureServiceImplTest {

    private static final int BATCH_SIZE = 10;
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-17T15:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalContributionRepository contributionRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private GoalFailureNotificationTrigger failureNotificationTrigger;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private GoalForfeitChargeCounter forfeitChargeCounter;

    @Mock
    private ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher resourceChangedPublisher;

    private Clock clock;
    private GoalClosureServiceImpl service;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(FIXED_INSTANT, UTC);
        service = new GoalClosureServiceImpl(
                goalRepository,
                contributionRepository,
                bankHoldClient,
                failureNotificationTrigger,
                new TransactionTemplate(transactionManager),
                clock,
                forfeitChargeCounter,
                new GoalContributorsResourceSignal(resourceChangedPublisher),
                BATCH_SIZE
        );
    }

    private GoalEntity buildGoal(Long id, GoalStatus status, GoalFailurePolicy failurePolicy, LocalDateTime closesAt) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalRef(UUID.randomUUID())
                .courseId("COURSE_G11")
                .professorId("PROF_G11")
                .title("Meta colectiva de prueba")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Punto extra")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("500.00"))
                .confirmedAmount(new BigDecimal("300.00"))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(failurePolicy)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .build();
    }

    private GoalContributionEntity buildContribution(Long id, Long goalId, GoalContributionStatus status) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalId(goalId)
                .studentId("std-" + id)
                .holdId("hold-" + id)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .confirmedAmount(new BigDecimal("150.00"))
                .pendingAmount(BigDecimal.ZERO)
                .build();
    }

    @Nested
    @DisplayName("Configuration & Validation")
    class ConfigurationTests {

        @Test
        @DisplayName("constructor rejects batch size below 1")
        void constructor_shouldRejectInvalidBatchSize() {
            assertThrows(IllegalStateException.class, () ->
                    new GoalClosureServiceImpl(
                            goalRepository,
                            contributionRepository,
                            bankHoldClient,
                            failureNotificationTrigger,
                            new TransactionTemplate(transactionManager),
                            clock,
                            forfeitChargeCounter,
                            new GoalContributorsResourceSignal(resourceChangedPublisher),
                            0
                    ));
        }
    }

    @Nested
    @DisplayName("closeOverdueGoals: batch sweeping & failure isolation")
    class BatchSweepingTests {

        @Test
        @DisplayName("empty batch does nothing")
        void closeOverdueGoals_shouldDoNothing_whenNoGoalsOverdue() {
            when(goalRepository.findByStatusAndClosesAtLessThanEqual(eq(GoalStatus.OPEN), eq(NOW), eq(Limit.of(BATCH_SIZE))))
                    .thenReturn(List.of());

            service.closeOverdueGoals();

            verify(goalRepository, never()).findById(any());
        }

        @Test
        @DisplayName("closes each goal returned in the batch")
        void closeOverdueGoals_shouldCloseEachGoalInBatch() {
            GoalEntity goal1 = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(10));
            GoalEntity goal2 = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));

            when(goalRepository.findByStatusAndClosesAtLessThanEqual(eq(GoalStatus.OPEN), eq(NOW), eq(Limit.of(BATCH_SIZE))))
                    .thenReturn(List.of(goal1, goal2));

            GoalClosureServiceImpl spiedService = spy(service);
            doNothing().when(spiedService).closeGoal(1L);
            doNothing().when(spiedService).closeGoal(2L);

            spiedService.closeOverdueGoals();

            verify(spiedService, times(1)).closeGoal(1L);
            verify(spiedService, times(1)).closeGoal(2L);
        }

        @Test
        @DisplayName("ObjectOptimisticLockingFailureException on one goal skips without error and continues batch")
        void closeOverdueGoals_shouldSkipOptimisticLockFailure_andContinueBatch() {
            GoalEntity goal1 = buildGoal(10L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(10));
            GoalEntity goal2 = buildGoal(11L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            GoalEntity goal3 = buildGoal(12L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(1));

            when(goalRepository.findByStatusAndClosesAtLessThanEqual(eq(GoalStatus.OPEN), eq(NOW), eq(Limit.of(BATCH_SIZE))))
                    .thenReturn(List.of(goal1, goal2, goal3));

            GoalClosureServiceImpl spiedService = spy(service);
            doNothing().when(spiedService).closeGoal(10L);
            doThrow(new ObjectOptimisticLockingFailureException(GoalEntity.class, 11L))
                    .when(spiedService).closeGoal(11L);
            doNothing().when(spiedService).closeGoal(12L);

            spiedService.closeOverdueGoals();

            verify(spiedService, times(1)).closeGoal(10L);
            verify(spiedService, times(1)).closeGoal(11L);
            verify(spiedService, times(1)).closeGoal(12L);
        }

        @Test
        @DisplayName("RuntimeException on one goal is caught and logged without aborting remaining goals")
        void closeOverdueGoals_shouldIsolateUnexpectedFailure_andContinueBatch() {
            GoalEntity goal1 = buildGoal(10L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(10));
            GoalEntity goal2 = buildGoal(11L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));

            when(goalRepository.findByStatusAndClosesAtLessThanEqual(eq(GoalStatus.OPEN), eq(NOW), eq(Limit.of(BATCH_SIZE))))
                    .thenReturn(List.of(goal1, goal2));

            GoalClosureServiceImpl spiedService = spy(service);
            doThrow(new RuntimeException("database timeout")).when(spiedService).closeGoal(10L);
            doNothing().when(spiedService).closeGoal(11L);

            spiedService.closeOverdueGoals();

            verify(spiedService, times(1)).closeGoal(10L);
            verify(spiedService, times(1)).closeGoal(11L);
        }
    }

    @Nested
    @DisplayName("closeGoal: single-goal closure lifecycle and rules")
    class SingleGoalClosureTests {

        @Test
        @DisplayName("skips if goal is not found")
        void closeGoal_shouldSkip_whenGoalNotFound() {
            when(goalRepository.findById(99L)).thenReturn(Optional.empty());

            service.closeGoal(99L);

            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository);
        }

        @Test
        @DisplayName("skips if goal is no longer in OPEN status")
        void closeGoal_shouldSkip_whenGoalNotOpen() {
            GoalEntity settlingGoal = buildGoal(1L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.minusMinutes(10));
            when(goalRepository.findById(1L)).thenReturn(Optional.of(settlingGoal));

            service.closeGoal(1L);

            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository);
        }

        @Test
        @DisplayName("skips if goal closesAt is in the future")
        void closeGoal_shouldSkip_whenClosesAtInFuture() {
            GoalEntity futureGoal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusMinutes(10));
            when(goalRepository.findById(1L)).thenReturn(Optional.of(futureGoal));

            service.closeGoal(1L);

            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository);
        }

        @Test
        @DisplayName("goal without HELD nor in-flight contributions transitions directly to FAILED")
        void closeGoal_shouldFailDirectly_whenNoHeldNorInFlightContributions() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of());

            service.closeGoal(1L);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository, times(1)).saveAndFlush(goal);
            verify(failureNotificationTrigger).onGoalFailedWithForfeit(goal);
        }

        @Test
        @DisplayName("goal with only REJECTED or RELEASED contributions transitions directly to FAILED")
        void closeGoal_shouldFailDirectly_whenOnlyInactiveContributionsExist() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            // findByGoalIdAndStatusIn returns empty for HELD, HOLD_REQUESTED, INCREASE_REQUESTED
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of());

            service.closeGoal(1L);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository, times(1)).saveAndFlush(goal);
            verify(failureNotificationTrigger).onGoalFailedWithRefund(goal);
        }

        @Test
        @DisplayName("goal with HELD contributions and onFailure=REFUND delegates to failWithRefund")
        void closeGoal_shouldDelegateToFailWithRefund_whenHeldContributionsAndRefundPolicy() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            GoalContributionEntity contribution = buildContribution(101L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of(contribution));

            GoalClosureServiceImpl spiedService = spy(service);
            spiedService.closeGoal(1L);

            verify(spiedService, times(1)).failWithRefund(goal);
            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository, times(1)).saveAndFlush(goal);
        }

        @Test
        @DisplayName("goal with in-flight HOLD_REQUESTED and onFailure=REFUND delegates to failWithRefund")
        void closeGoal_shouldDelegateToFailWithRefund_whenInFlightContributionAndRefundPolicy() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            GoalContributionEntity contribution = buildContribution(102L, 1L, GoalContributionStatus.HOLD_REQUESTED);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of(contribution));

            GoalClosureServiceImpl spiedService = spy(service);
            spiedService.closeGoal(1L);

            verify(spiedService, times(1)).failWithRefund(goal);
            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository, times(1)).saveAndFlush(goal);
        }

        @Test
        @DisplayName("goal with HELD contributions and onFailure=FORFEIT delegates to failWithForfeit")
        void closeGoal_shouldDelegateToFailWithForfeit_whenHeldContributionsAndForfeitPolicy() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity contribution = buildContribution(103L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of(contribution));

            GoalClosureServiceImpl spiedService = spy(service);
            spiedService.closeGoal(1L);

            verify(spiedService, times(1)).failWithForfeit(goal);
            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
            verify(goalRepository, times(1)).saveAndFlush(goal);
        }

        @Test
        @DisplayName("goal with in-flight INCREASE_REQUESTED and onFailure=FORFEIT delegates to failWithForfeit")
        void closeGoal_shouldDelegateToFailWithForfeit_whenInFlightIncreaseAndForfeitPolicy() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity contribution = buildContribution(104L, 1L, GoalContributionStatus.INCREASE_REQUESTED);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), any(Collection.class)))
                    .thenReturn(List.of(contribution));

            GoalClosureServiceImpl spiedService = spy(service);
            spiedService.closeGoal(1L);

            verify(spiedService, times(1)).failWithForfeit(goal);
            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
        }
    }

    @Nested
    @DisplayName("failWithRefund: transitions to FAILED, releases held contributions, and triggers notification")
    class FailWithRefundTests {

        @Test
        @DisplayName("dispatches releaseHold for each HELD contribution with valid holdId and triggers notification")
        void failWithRefund_releasesHeldContributions_andNotifies() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            GoalContributionEntity held1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity held2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity heldNoHold = buildContribution(103L, 1L, GoalContributionStatus.HELD);
            heldNoHold.setHoldId(null);

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held1, held2, heldNoHold));

            service.failWithRefund(goal);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);

            ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
            ArgumentCaptor<BankHoldReleaseRequestDto> requestCaptor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);

            verify(bankHoldClient, times(2)).releaseHold(routingCaptor.capture(), requestCaptor.capture());

            List<SagaRouting> capturedRoutings = routingCaptor.getAllValues();
            List<BankHoldReleaseRequestDto> capturedRequests = requestCaptor.getAllValues();

            assertEquals(101L, capturedRoutings.get(0).aggregateId());
            assertEquals("hold-101", capturedRequests.get(0).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED, capturedRequests.get(0).releaseReason());

            assertEquals(102L, capturedRoutings.get(1).aggregateId());
            assertEquals("hold-102", capturedRequests.get(1).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED, capturedRequests.get(1).releaseReason());

            verify(failureNotificationTrigger).onGoalFailedWithRefund(goal);
        }

        @Test
        @DisplayName("does not re-transition if goal is already in FAILED status")
        void failWithRefund_doesNotReFail_whenAlreadyFailed() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FAILED, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.failWithRefund(goal);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalFailedWithRefund(goal);
        }
    }

    @Nested
    @DisplayName("failWithForfeit: transitions to FORFEITING, dispatches collective confirm or fails directly")
    class FailWithForfeitTests {

        @Test
        @DisplayName("dispatches confirmCollectivePurchase when HELD contributions exist")
        void failWithForfeit_dispatchesCollectiveConfirm_whenHeldContributionsExist() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity held1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity held2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held1, held2));

            service.failWithForfeit(goal);

            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);

            ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
            ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> requestCaptor =
                    ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);

            verify(bankHoldClient).confirmCollectivePurchase(routingCaptor.capture(), requestCaptor.capture());

            SagaRouting capturedRouting = routingCaptor.getValue();
            BankCollectivePurchaseConfirmRequestDto capturedRequest = requestCaptor.getValue();

            assertEquals(OutboxEventEntity.AGGREGATE_GOAL, capturedRouting.aggregateType());
            assertEquals(1L, capturedRouting.aggregateId());
            assertEquals("COURSE_G11:" + goal.bankOrderId(), capturedRouting.messageKey());

            assertEquals(goal.bankOrderId(), capturedRequest.orderId());
            assertEquals(goal.getCourseId(), capturedRequest.courseId());
            assertEquals(List.of("hold-101", "hold-102"), capturedRequest.expectedHoldIds());
            assertEquals(new BigDecimal("300.00"), capturedRequest.expectedTotalAmount());
            assertEquals(GoalSettlementType.GOAL_FORFEITED, capturedRequest.settlement());
        }

        @Test
        @DisplayName("transitions directly to FAILED and notifies when no HELD contributions exist")
        void failWithForfeit_transitionsDirectlyToFailed_whenNoHeldContributions() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.failWithForfeit(goal);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository, times(2)).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalFailedWithForfeit(goal);
        }
    }

    @Nested
    @DisplayName("applyForfeitConfirmed: marks contributions CHARGED, transitions goal to FAILED, and notifies")
    class ApplyForfeitConfirmedTests {

        @Test
        @DisplayName("transitions goal to FAILED, contributions to CHARGED, and triggers notification")
        void applyForfeitConfirmed_success() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity held1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity held2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held1, held2));

            service.applyForfeitConfirmed(goal.getGoalRef());

            assertEquals(GoalContributionStatus.CHARGED, held1.getStatus());
            assertEquals(GoalContributionStatus.CHARGED, held2.getStatus());
            verify(contributionRepository).saveAll(List.of(held1, held2));

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verify(failureNotificationTrigger).onGoalFailedWithForfeit(goal);
            verify(resourceChangedPublisher).publish(goal.getOrganizationId(), goal.getCourseId(), 1L,
                    ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto.forCourseStaff(
                            "market.goal-contributors", goal.getCourseId(), "goal_id", 1L));
        }

        @Test
        @DisplayName("tpi-market#445: a forfeit confirmed with no HELD contribution sends no contributors signal")
        void applyForfeitConfirmed_withoutHeldContributions_doesNotSignal() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.applyForfeitConfirmed(goal.getGoalRef());

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verifyNoInteractions(resourceChangedPublisher);
        }

        @Test
        @DisplayName("ignores confirmation when goal is not in FORFEITING status")
        void applyForfeitConfirmed_ignoresNonForfeitingGoal() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));

            service.applyForfeitConfirmed(goal.getGoalRef());

            assertEquals(GoalStatus.OPEN, goal.getStatus());
            verify(goalRepository, never()).saveAndFlush(goal);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("does nothing when goal is not found")
        void applyForfeitConfirmed_goalNotFound() {
            UUID unknown = UUID.randomUUID();
            when(goalRepository.findByGoalRef(unknown)).thenReturn(Optional.empty());

            service.applyForfeitConfirmed(unknown);

            verifyNoInteractions(failureNotificationTrigger);
        }
    }

    @Nested
    @DisplayName("applyForfeitRejected: recalculates with remaining held contributions or fails if none remain")
    class ApplyForfeitRejectedTests {

        @Test
        @DisplayName("recalculates with remaining HELD contributions and re-dispatches confirmation")
        void applyForfeitRejected_redispatchesWithRemainingHeldContributions() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity remainingHeld = buildContribution(102L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(remainingHeld));

            service.applyForfeitRejected(goal.getGoalRef(), "STUDENT_UNENROLLED");

            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
            ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> captor =
                    ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
            verify(bankHoldClient).confirmCollectivePurchase(any(), captor.capture());

            assertEquals(List.of("hold-102"), captor.getValue().expectedHoldIds());
            assertEquals(new BigDecimal("150.00"), captor.getValue().expectedTotalAmount());
            assertEquals(GoalSettlementType.GOAL_FORFEITED, captor.getValue().settlement());
        }

        @Test
        @DisplayName("transitions goal to FAILED and notifies when no HELD contributions remain")
        void applyForfeitRejected_failsWhenNoRemainingHeldContributions() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.applyForfeitRejected(goal.getGoalRef(), "STUDENT_UNENROLLED");

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalFailedWithForfeit(goal);
        }

        @Test
        @DisplayName("TECHNICAL_FAILURE below the cap re-dispatches the forfeit charge (#374)")
        void applyForfeitRejected_technicalFailureBelowCap_redispatches() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity held = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));
            when(forfeitChargeCounter.forfeitChargesOf(goal))
                    .thenReturn(GoalProperties.DEFAULT_SETTLEMENT_MAX_ATTEMPTS - 1);

            service.applyForfeitRejected(goal.getGoalRef(), "TECHNICAL_FAILURE");

            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
            verify(bankHoldClient).confirmCollectivePurchase(any(), any());
            verify(bankHoldClient, never()).releaseHold(any(), any());
        }

        @Test
        @DisplayName("TECHNICAL_FAILURE at the cap fails the goal and releases its holds (#374)")
        void applyForfeitRejected_technicalFailureAtCap_failsWithRefund() {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity held1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity held2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held1, held2));
            when(forfeitChargeCounter.forfeitChargesOf(goal))
                    .thenReturn(GoalProperties.DEFAULT_SETTLEMENT_MAX_ATTEMPTS);

            service.applyForfeitRejected(goal.getGoalRef(), "TECHNICAL_FAILURE");

            assertFailedWithRefund(goal, "hold-101", "hold-102");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"HOLD_SET_MISMATCH", "BATCH_TOO_LARGE"})
        @DisplayName("a rejection that would repeat with the same batch is never retried (#374)")
        void applyForfeitRejected_unretriableReason_failsWithRefundOnFirstRejection(String reason) {
            GoalEntity goal = buildGoal(1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            GoalContributionEntity held = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));

            service.applyForfeitRejected(goal.getGoalRef(), reason);

            assertFailedWithRefund(goal, "hold-101");
            verifyNoInteractions(forfeitChargeCounter);
        }

        private void assertFailedWithRefund(GoalEntity goal, String... holdIds) {
            assertEquals(GoalStatus.FAILED, goal.getStatus());
            verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any());
            ArgumentCaptor<BankHoldReleaseRequestDto> captor = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(holdIds.length)).releaseHold(any(), captor.capture());
            assertEquals(List.of(holdIds), captor.getAllValues().stream().map(BankHoldReleaseRequestDto::holdId).toList());
            assertTrue(captor.getAllValues().stream()
                    .allMatch(r -> r.releaseReason() == BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED));
            verify(failureNotificationTrigger).onForfeitRefunded(goal);
            verify(failureNotificationTrigger, never()).onGoalFailedWithForfeit(goal);
            verify(failureNotificationTrigger, never()).onGoalFailedWithRefund(goal);
        }

        @Test
        @DisplayName("ignores rejection when goal is not in FORFEITING status")
        void applyForfeitRejected_ignoresNonForfeitingGoal() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));

            service.applyForfeitRejected(goal.getGoalRef(), "STUDENT_UNENROLLED");

            assertEquals(GoalStatus.OPEN, goal.getStatus());
            verify(goalRepository, never()).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
        }
    }

    @Nested
    @DisplayName("cancel (US-9475 / Task #9544)")
    class CancelGoalTests {

        @Test
        @DisplayName("cancels open goal, releases holds with COLLECTIVE_CANCELLED even under FORFEIT policy, and notifies")
        void cancel_cancelsOpenGoalAndReleasesHoldsWithCollectiveCancelled() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.plusDays(10));
            GoalContributionEntity c1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            GoalContributionEntity c2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(c1, c2));

            service.cancel(goal);

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);

            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(2)).releaseHold(any(), captor.capture());

            List<BankHoldReleaseRequestDto> requests = captor.getAllValues();
            assertEquals(2, requests.size());
            assertEquals("hold-101", requests.get(0).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, requests.get(0).releaseReason());
            assertEquals("hold-102", requests.get(1).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, requests.get(1).releaseReason());

            verify(failureNotificationTrigger).onGoalCancelled(goal);
        }

        @Test
        @DisplayName("cancels open goal without held contributions without calling bank")
        void cancel_cancelsOpenGoalWithoutHeldContributions() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(10));

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.cancel(goal);

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalCancelled(goal);
        }

        @Test
        @DisplayName("skips hold release when contribution holdId is null or blank")
        void cancel_skipsHoldReleaseWhenHoldIdBlank() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(10));
            GoalContributionEntity c1 = buildContribution(101L, 1L, GoalContributionStatus.HELD);
            c1.setHoldId(null);
            GoalContributionEntity c2 = buildContribution(102L, 1L, GoalContributionStatus.HELD);
            c2.setHoldId("   ");

            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(c1, c2));

            service.cancel(goal);

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalCancelled(goal);
        }
    }

    @Nested
    @DisplayName("cancelGoalsOnCourseArchived (US-9476 / Task #9549, issue #357)")
    class CancelGoalsOnCourseArchivedTests {

        @Test
        @DisplayName("discards DRAFT goals for archived course cohort")
        void cancelGoalsOnCourseArchived_discardsDraftGoals() {
            GoalEntity draftGoal = buildGoal(1L, GoalStatus.DRAFT, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(draftGoal));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertTrue(draftGoal.getDeleted());
            assertEquals(GoalStatus.DRAFT, draftGoal.getStatus());
            verify(goalRepository).save(draftGoal);
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("cancels OPEN goals without held contributions and notifies, without hold release commands")
        void cancelGoalsOnCourseArchived_cancelsOpenGoalsWithoutHeldContributions() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of());

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertEquals(GoalStatus.CANCELLED, openGoal.getStatus());
            verify(goalRepository).saveAndFlush(openGoal);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(openGoal);
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("cancels OPEN goals and releases each held contribution with COLLECTIVE_CANCELLED, "
                + "even under FORFEIT policy")
        void cancelGoalsOnCourseArchived_releasesHeldContributionsOfOpenGoals() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.plusDays(5));
            GoalContributionEntity c1 = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            GoalContributionEntity c2 = buildContribution(202L, 2L, GoalContributionStatus.HELD);
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(c1, c2));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertEquals(GoalStatus.CANCELLED, openGoal.getStatus());
            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(2)).releaseHold(any(), captor.capture());
            List<BankHoldReleaseRequestDto> requests = captor.getAllValues();
            assertEquals("hold-201", requests.get(0).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, requests.get(0).releaseReason());
            assertEquals("hold-202", requests.get(1).holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, requests.get(1).releaseReason());
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(openGoal);
            verify(failureNotificationTrigger, never()).onGoalCancelled(any());
        }

        @Test
        @DisplayName("skips held contributions without a hold id when an OPEN goal is archived")
        void cancelGoalsOnCourseArchived_skipsContributionsWithoutHoldId() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalContributionEntity withHold = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            GoalContributionEntity withoutHold = buildContribution(202L, 2L, GoalContributionStatus.HELD);
            withoutHold.setHoldId(null);
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(withHold, withoutHold));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(1)).releaseHold(any(), captor.capture());
            assertEquals("hold-201", captor.getValue().holdId());
        }

        @Test
        @DisplayName("marks cancelPending on SETTLING goals without hold release commands")
        void cancelGoalsOnCourseArchived_marksCancelPendingOnSettlingGoals() {
            GoalEntity settlingGoal = buildGoal(3L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(settlingGoal));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertTrue(settlingGoal.getCancelPending());
            assertEquals(GoalStatus.SETTLING, settlingGoal.getStatus());
            verify(goalRepository).saveAndFlush(settlingGoal);
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("marks cancelPending on FORFEITING goals without hold release commands")
        void cancelGoalsOnCourseArchived_marksCancelPendingOnForfeitingGoals() {
            GoalEntity forfeitingGoal = buildGoal(
                    4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusDays(1));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(forfeitingGoal));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertTrue(forfeitingGoal.getCancelPending());
            assertEquals(GoalStatus.FORFEITING, forfeitingGoal.getStatus());
            verify(goalRepository).saveAndFlush(forfeitingGoal);
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("ignores goals in terminal states FUNDED, FAILED, and CANCELLED")
        void cancelGoalsOnCourseArchived_ignoresTerminalGoals() {
            GoalEntity funded = buildGoal(5L, GoalStatus.FUNDED, GoalFailurePolicy.REFUND, NOW.minusDays(2));
            GoalEntity failed = buildGoal(6L, GoalStatus.FAILED, GoalFailurePolicy.REFUND, NOW.minusDays(2));
            GoalEntity cancelled = buildGoal(7L, GoalStatus.CANCELLED, GoalFailurePolicy.REFUND, NOW.minusDays(2));

            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(funded, failed, cancelled));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertEquals(GoalStatus.FUNDED, funded.getStatus());
            assertEquals(GoalStatus.FAILED, failed.getStatus());
            assertEquals(GoalStatus.CANCELLED, cancelled.getStatus());
            verify(goalRepository, never()).save(any());
            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("handles course with goals in each status simultaneously")
        void cancelGoalsOnCourseArchived_handlesAllStatusesSimultaneously() {
            GoalEntity draft = buildGoal(1L, GoalStatus.DRAFT, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity open = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity settling = buildGoal(3L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity forfeiting = buildGoal(
                    4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusDays(1));
            GoalEntity funded = buildGoal(5L, GoalStatus.FUNDED, GoalFailurePolicy.REFUND, NOW.minusDays(2));
            GoalEntity failed = buildGoal(6L, GoalStatus.FAILED, GoalFailurePolicy.REFUND, NOW.minusDays(2));
            GoalEntity cancelled = buildGoal(7L, GoalStatus.CANCELLED, GoalFailurePolicy.REFUND, NOW.minusDays(2));

            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(draft, open, settling, forfeiting, funded, failed, cancelled));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertTrue(draft.getDeleted());
            assertEquals(GoalStatus.CANCELLED, open.getStatus());
            assertTrue(settling.getCancelPending());
            assertEquals(GoalStatus.SETTLING, settling.getStatus());
            assertTrue(forfeiting.getCancelPending());
            assertEquals(GoalStatus.FORFEITING, forfeiting.getStatus());
            assertEquals(GoalStatus.FUNDED, funded.getStatus());
            assertEquals(GoalStatus.FAILED, failed.getStatus());
            assertEquals(GoalStatus.CANCELLED, cancelled.getStatus());

            verify(goalRepository).save(draft);
            verify(goalRepository).saveAndFlush(open);
            verify(goalRepository).saveAndFlush(settling);
            verify(goalRepository).saveAndFlush(forfeiting);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(open);
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("no-op when courseId is null or blank")
        void cancelGoalsOnCourseArchived_noOpWhenCourseIdBlank() {
            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, null);
            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "   ");
            verifyNoInteractions(goalRepository);
        }

        @Test
        @DisplayName("charge rejection on goal with cancelPending transitions to CANCELLED and notifies")
        void applyForfeitRejected_cancelsGoalWhenCancelPendingIsTrue() {
            GoalEntity goal = buildGoal(
                    1L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            goal.markCancelPending();

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("charge rejection on SETTLING goal with cancelPending transitions to CANCELLED and notifies")
        void applyForfeitRejected_cancelsSettlingGoalWhenCancelPendingIsTrue() {
            GoalEntity goal = buildGoal(2L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            goal.markCancelPending();

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            verify(goalRepository).saveAndFlush(goal);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("charge rejection on goal with cancelPending releases every contribution still held")
        void applyForfeitRejected_releasesHeldContributionsWhenCancelPendingIsTrue() {
            GoalEntity goal = buildGoal(
                    4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            goal.markCancelPending();
            GoalContributionEntity c1 = buildContribution(401L, 4L, GoalContributionStatus.HELD);
            GoalContributionEntity c2 = buildContribution(402L, 4L, GoalContributionStatus.HELD);

            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(4L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(c1, c2));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(2)).releaseHold(any(), captor.capture());
            assertEquals(List.of("hold-401", "hold-402"),
                    captor.getAllValues().stream().map(BankHoldReleaseRequestDto::holdId).toList());
            assertTrue(captor.getAllValues().stream()
                    .allMatch(r -> r.releaseReason() == BankHoldReleaseReason.COLLECTIVE_CANCELLED));
            verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any());
            verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
        }

        @ParameterizedTest
        @EnumSource(GoalFailurePolicy.class)
        @DisplayName("archive releases with COLLECTIVE_CANCELLED whatever the failure policy (issue #357 D2)")
        void cancelGoalsOnCourseArchived_releasesWithCollectiveCancelledForEveryPolicy(GoalFailurePolicy policy) {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, policy, NOW.plusDays(5));
            GoalContributionEntity held = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient).releaseHold(any(), captor.capture());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, captor.getValue().releaseReason());
            assertEquals("hold-201", captor.getValue().holdId());
        }

        @Test
        @DisplayName("archive routes each release as its contribution, keyed by the goal's collective key (D4)")
        void cancelGoalsOnCourseArchived_routesEachReleaseAsItsContribution() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalContributionEntity held = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
            verify(bankHoldClient).releaseHold(routing.capture(), any());
            assertEquals(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, routing.getValue().aggregateType());
            assertEquals(201L, routing.getValue().aggregateId());
            assertEquals("std-201", routing.getValue().studentId());
            assertEquals("COURSE_G11:" + openGoal.bankOrderId(), routing.getValue().messageKey());
            assertEquals(TestOrganizations.ORG_A, routing.getValue().organizationId());
        }

        @Test
        @DisplayName("archive saves the cancelled goal, then releases, then notifies (D3)")
        void cancelGoalsOnCourseArchived_savesThenReleasesThenNotifies() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalContributionEntity held = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            InOrder order = inOrder(goalRepository, bankHoldClient, failureNotificationTrigger);
            order.verify(goalRepository).saveAndFlush(openGoal);
            order.verify(bankHoldClient).releaseHold(any(), any());
            order.verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(openGoal);
        }

        @Test
        @DisplayName("archive skips a held contribution whose hold id is blank")
        void cancelGoalsOnCourseArchived_skipsContributionsWithBlankHoldId() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalContributionEntity blank = buildContribution(201L, 2L, GoalContributionStatus.HELD);
            blank.setHoldId("   ");
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(blank));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            assertEquals(GoalStatus.CANCELLED, openGoal.getStatus());
            verifyNoInteractions(bankHoldClient);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(openGoal);
        }

        @Test
        @DisplayName("archive releases the holds of every open goal of the cohort, each with its own key")
        void cancelGoalsOnCourseArchived_releasesEveryOpenGoalOfTheCohort() {
            GoalEntity first = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity second = buildGoal(3L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, NOW.plusDays(5));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(first, second));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(buildContribution(201L, 2L, GoalContributionStatus.HELD)));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(3L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(buildContribution(301L, 3L, GoalContributionStatus.HELD),
                            buildContribution(302L, 3L, GoalContributionStatus.HELD)));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
            ArgumentCaptor<BankHoldReleaseRequestDto> request =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(3)).releaseHold(routing.capture(), request.capture());
            assertEquals(List.of("hold-201", "hold-301", "hold-302"),
                    request.getAllValues().stream().map(BankHoldReleaseRequestDto::holdId).toList());
            assertEquals(List.of("COURSE_G11:" + first.bankOrderId(), "COURSE_G11:" + second.bankOrderId(),
                            "COURSE_G11:" + second.bankOrderId()),
                    routing.getAllValues().stream().map(SagaRouting::messageKey).toList());
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(first);
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(second);
        }

        @Test
        @DisplayName("archive never looks up nor releases the holds of SETTLING, FORFEITING or DRAFT goals")
        void cancelGoalsOnCourseArchived_neverReleasesSettlingForfeitingOrDraftGoals() {
            GoalEntity draft = buildGoal(1L, GoalStatus.DRAFT, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity settling = buildGoal(3L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            GoalEntity forfeiting = buildGoal(4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusDays(1));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(draft, settling, forfeiting));

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11");

            verifyNoInteractions(contributionRepository, bankHoldClient);
        }

        @Test
        @DisplayName("archive looks goals up in the event's organization only")
        void cancelGoalsOnCourseArchived_scopesByTheEventOrganization() {
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_B, "COURSE_G11"))
                    .thenReturn(List.of());

            service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_B, "COURSE_G11");

            verify(goalRepository, never()).findByOrganizationIdAndCourseIdAndDeletedFalse(
                    TestOrganizations.ORG_A, "COURSE_G11");
            verifyNoInteractions(contributionRepository, bankHoldClient, failureNotificationTrigger);
        }

        @Test
        @DisplayName("a failed release propagates and the cancellation is not notified, so the event is retried")
        void cancelGoalsOnCourseArchived_failedReleasePropagatesWithoutNotifying() {
            GoalEntity openGoal = buildGoal(2L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "COURSE_G11"))
                    .thenReturn(List.of(openGoal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(2L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(buildContribution(201L, 2L, GoalContributionStatus.HELD)));
            IllegalStateException failure = new IllegalStateException("outbox down");
            doThrow(failure).when(bankHoldClient).releaseHold(any(), any());

            IllegalStateException thrown = assertThrows(IllegalStateException.class,
                    () -> service.cancelGoalsOnCourseArchived(TestOrganizations.ORG_A, "COURSE_G11"));

            assertEquals(failure, thrown);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("charge rejection on SETTLING goal with cancelPending releases every contribution still held")
        void applyForfeitRejected_releasesHeldContributionsOfSettlingGoalWhenCancelPending() {
            GoalEntity goal = buildGoal(3L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            goal.markCancelPending();
            GoalContributionEntity held = buildContribution(301L, 3L, GoalContributionStatus.HELD);
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(3L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(held));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            assertEquals(GoalStatus.CANCELLED, goal.getStatus());
            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient).releaseHold(any(), captor.capture());
            assertEquals("hold-301", captor.getValue().holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_CANCELLED, captor.getValue().releaseReason());
            verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
        }

        @Test
        @DisplayName("charge rejection with cancelPending skips contributions without a hold id")
        void applyForfeitRejected_cancelPendingSkipsContributionsWithoutHoldId() {
            GoalEntity goal = buildGoal(4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            goal.markCancelPending();
            GoalContributionEntity withHold = buildContribution(401L, 4L, GoalContributionStatus.HELD);
            GoalContributionEntity withoutHold = buildContribution(402L, 4L, GoalContributionStatus.HELD);
            withoutHold.setHoldId(null);
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(4L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(withHold, withoutHold));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient, times(1)).releaseHold(any(), captor.capture());
            assertEquals("hold-401", captor.getValue().holdId());
        }

        @Test
        @DisplayName("charge rejection with cancelPending saves, then releases, then notifies")
        void applyForfeitRejected_cancelPendingSavesThenReleasesThenNotifies() {
            GoalEntity goal = buildGoal(4L, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT, NOW.minusMinutes(5));
            goal.markCancelPending();
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(4L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(buildContribution(401L, 4L, GoalContributionStatus.HELD)));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            InOrder order = inOrder(goalRepository, bankHoldClient, failureNotificationTrigger);
            order.verify(goalRepository).saveAndFlush(goal);
            order.verify(bankHoldClient).releaseHold(any(), any());
            order.verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
            verify(failureNotificationTrigger, never()).onGoalFailedWithForfeit(any());
        }

        @Test
        @DisplayName("charge rejection for an unknown goal changes nothing")
        void applyForfeitRejected_unknownGoalChangesNothing() {
            UUID goalRef = UUID.randomUUID();
            when(goalRepository.findByGoalRef(goalRef)).thenReturn(Optional.empty());

            service.applyForfeitRejected(goalRef, "HOLD_SET_MISMATCH");

            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository, bankHoldClient, failureNotificationTrigger);
        }

        @Test
        @DisplayName("charge rejection on SETTLING goal without cancelPending is ignored: the settlement service owns it")
        void applyForfeitRejected_ignoresSettlingGoalWithoutCancelPending() {
            GoalEntity goal = buildGoal(3L, GoalStatus.SETTLING, GoalFailurePolicy.REFUND, NOW.plusDays(5));
            when(goalRepository.findByGoalRef(goal.getGoalRef())).thenReturn(Optional.of(goal));

            service.applyForfeitRejected(goal.getGoalRef(), "HOLD_SET_MISMATCH");

            assertEquals(GoalStatus.SETTLING, goal.getStatus());
            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(bankHoldClient, failureNotificationTrigger);
        }
    }

    @Nested
    @DisplayName("Pending closes_at extension coordination (US-9477 T03 / Task-9553)")
    class PendingExtensionCoordinationTests {

        @Test
        @DisplayName("skips closure when goal has pending extension and extension timeout has not expired")
        void closeGoal_shouldSkipClosure_whenExtensionPendingAndTimeoutActive() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            goal.requestClosesAtExtension(NOW.plusDays(7), NOW.minusMinutes(2));

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));

            service.closeGoal(1L);

            assertEquals(GoalStatus.OPEN, goal.getStatus());
            assertEquals(NOW.plusDays(7), goal.getPendingClosesAt());
            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository);
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }

        @Test
        @DisplayName("discards pending extension and closes goal under REFUND policy when extension timeout has expired")
        void closeGoal_shouldDiscardPendingAndCloseWithRefund_whenExtensionTimeoutExpired() {
            LocalDateTime originalClosesAt = NOW.minusMinutes(15);
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, originalClosesAt);
            goal.requestClosesAtExtension(NOW.plusDays(7), NOW.minusMinutes(12));

            GoalContributionEntity contribution = buildContribution(101L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(
                    GoalContributionStatus.HELD,
                    GoalContributionStatus.HOLD_REQUESTED,
                    GoalContributionStatus.INCREASE_REQUESTED))))
                    .thenReturn(List.of(contribution));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(contribution));

            service.closeGoal(1L);

            assertEquals(GoalStatus.FAILED, goal.getStatus());
            assertEquals(originalClosesAt, goal.getClosesAt());
            org.junit.jupiter.api.Assertions.assertNull(goal.getPendingClosesAt());
            org.junit.jupiter.api.Assertions.assertNull(goal.getPendingClosesAtRequestedAt());

            verify(goalRepository).saveAndFlush(goal);
            ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                    ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
            verify(bankHoldClient).releaseHold(any(), captor.capture());
            assertEquals("hold-101", captor.getValue().holdId());
            assertEquals(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED, captor.getValue().releaseReason());
            verify(failureNotificationTrigger).onGoalFailedWithRefund(goal);
        }

        @Test
        @DisplayName("discards pending extension and closes goal under FORFEIT policy when extension timeout has expired")
        void closeGoal_shouldDiscardPendingAndCloseWithForfeit_whenExtensionTimeoutExpired() {
            LocalDateTime originalClosesAt = NOW.minusMinutes(15);
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT, originalClosesAt);
            goal.requestClosesAtExtension(NOW.plusDays(7), NOW.minusMinutes(12));

            GoalContributionEntity contribution = buildContribution(101L, 1L, GoalContributionStatus.HELD);

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(
                    GoalContributionStatus.HELD,
                    GoalContributionStatus.HOLD_REQUESTED,
                    GoalContributionStatus.INCREASE_REQUESTED))))
                    .thenReturn(List.of(contribution));
            when(contributionRepository.findByGoalIdAndStatusIn(eq(1L), eq(Set.of(GoalContributionStatus.HELD))))
                    .thenReturn(List.of(contribution));

            service.closeGoal(1L);

            assertEquals(GoalStatus.FORFEITING, goal.getStatus());
            assertEquals(originalClosesAt, goal.getClosesAt());
            org.junit.jupiter.api.Assertions.assertNull(goal.getPendingClosesAt());
            org.junit.jupiter.api.Assertions.assertNull(goal.getPendingClosesAtRequestedAt());

            verify(goalRepository).saveAndFlush(goal);
            ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> captor =
                    ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
            verify(bankHoldClient).confirmCollectivePurchase(any(), captor.capture());
            assertEquals(List.of("hold-101"), captor.getValue().expectedHoldIds());
            assertEquals(GoalSettlementType.GOAL_FORFEITED, captor.getValue().settlement());
        }

        @Test
        @DisplayName("confirmed extension before closure updates closes_at to future so goal is not closed")
        void closeGoal_shouldNotClose_whenExtensionConfirmedBeforeClosure() {
            GoalEntity goal = buildGoal(1L, GoalStatus.OPEN, GoalFailurePolicy.REFUND, NOW.minusMinutes(5));
            goal.requestClosesAtExtension(NOW.plusDays(7), NOW.minusMinutes(6));
            goal.applyPendingClosesAt();

            when(goalRepository.findById(1L)).thenReturn(Optional.of(goal));

            service.closeGoal(1L);

            assertEquals(GoalStatus.OPEN, goal.getStatus());
            assertEquals(NOW.plusDays(7), goal.getClosesAt());
            verify(goalRepository, never()).saveAndFlush(any());
            verifyNoInteractions(contributionRepository);
            verifyNoInteractions(bankHoldClient);
            verifyNoInteractions(failureNotificationTrigger);
        }
    }
}
