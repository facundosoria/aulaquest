package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementTrigger;
import ar.edu.utn.frc.tup.p4.services.impl.GoalContributorsResourceSignal;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("GoalHoldEventHandlerImpl: Accounting's answers to a goal contribution (US-9473 T04)")
class GoalHoldEventHandlerImplTest {

    private static final Long GOAL_ID = 21L;
    private static final Long CONTRIBUTION_ID = 77L;
    private static final String STUDENT_ID = "usr-student-t04";
    private static final String HOLD_ID = "h-1";
    private static final String LATE_HOLD_ID = "h-9";

    @Mock
    private GoalContributionRepository contributionRepository;

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private GoalSettlementTrigger goalSettlementTrigger;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private ResourceChangedPublisher resourceChangedPublisher;

    private GoalHoldEventHandlerImpl handler;

    @BeforeEach
    void setUp() {
        handler = new GoalHoldEventHandlerImpl(contributionRepository, goalRepository, bankHoldClient,
                goalSettlementTrigger, new TransactionTemplate(transactionManager),
                new GoalContributorsResourceSignal(resourceChangedPublisher));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static BigDecimal coins(long amount) {
        return BigDecimal.valueOf(amount).setScale(2);
    }

    private static GoalEntity goal(GoalStatus status, long committed, long confirmed, int contributors) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .goalRef(UUID.fromString("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f"))
                .courseId("COURSE_GOAL_T04")
                .professorId("PROF_T04")
                .title("Meta colectiva de las respuestas")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(coins(1000))
                .committedAmount(coins(committed))
                .confirmedAmount(coins(confirmed))
                .contributorsCount(contributors)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.of(2026, 11, 20, 10, 0))
                .status(status)
                .deleted(false)
                .build();
    }

    private static GoalContributionEntity contribution(GoalContributionStatus status, long confirmed, long pending,
            String holdId) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(CONTRIBUTION_ID)
                .goalId(GOAL_ID)
                .studentId(STUDENT_ID)
                .holdId(holdId)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .confirmedAmount(coins(confirmed))
                .pendingAmount(coins(pending))
                .build();
    }

    private void lockReturns(GoalEntity goal, GoalContributionEntity contribution) {
        when(contributionRepository.findGoalIdById(CONTRIBUTION_ID)).thenReturn(Optional.of(GOAL_ID));
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));
        when(contributionRepository.findById(CONTRIBUTION_ID)).thenReturn(Optional.of(contribution));
    }

    private static BankHoldResultDto.Granted granted(String holdId) {
        return new BankHoldResultDto.Granted("corr-1", holdId, Instant.parse("2026-11-20T11:00:00Z"));
    }

    private static BankHoldResultDto.Rejected rejected() {
        return new BankHoldResultDto.Rejected("INSUFFICIENT_BALANCE", "saldo insuficiente");
    }

    private static BankHoldIncreaseResultDto.Increased increased(String holdId, Long total) {
        return new BankHoldIncreaseResultDto.Increased(holdId, total == null ? null : BigDecimal.valueOf(total));
    }

    private static void assertGoal(GoalEntity goal, long committed, long confirmed, int contributors) {
        assertThat(goal.getCommittedAmount()).isEqualByComparingTo(coins(committed));
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo(coins(confirmed));
        assertThat(goal.getContributorsCount()).isEqualTo(contributors);
    }

    private static void assertContribution(GoalContributionEntity contribution, GoalContributionStatus status,
            long confirmed, long pending) {
        assertThat(contribution.getStatus()).isEqualTo(status);
        assertThat(contribution.getConfirmedAmount()).isEqualByComparingTo(coins(confirmed));
        assertThat(contribution.getPendingAmount()).isEqualByComparingTo(coins(pending));
    }

    private void verifyNoCommandNorTrigger() {
        verifyNoInteractions(bankHoldClient, goalSettlementTrigger);
    }

    private BankHoldReleaseRequestDto verifyLateRelease() {
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(routing.capture(), request.capture());
        assertThat(routing.getValue()).isEqualTo(SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID,
                "COURSE_GOAL_T04", "5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f", TestOrganizations.ORG_A));
        assertThat(request.getValue().correlationId()).isNull();
        assertThat(request.getValue().releaseReason()).isEqualTo(BankHoldReleaseReason.COLLECTIVE_LATE_CONTRIBUTION);
        return request.getValue();
    }

    private void verifyContributorsSignals(int count) {
        verify(resourceChangedPublisher, times(count)).publish(TestOrganizations.ORG_A, "COURSE_GOAL_T04", GOAL_ID,
                ResourceChangedPayloadDto.forCourseStaff("market.goal-contributors", "COURSE_GOAL_T04", "goal_id",
                        GOAL_ID));
        verifyNoMoreInteractions(resourceChangedPublisher);
    }

    // ---- requirements --------------------------------------------------------------------------

    @Nested
    @DisplayName("tpi-market#445: market.goal-contributors only when the listed contributors change")
    class ContributorsSignal {

        @Test
        @DisplayName("a created hold adds the contributor: one signal")
        void createdHoldSignals() {
            lockReturns(goal(GoalStatus.OPEN, 500, 300, 2),
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            verifyContributorsSignals(1);
        }

        @Test
        @DisplayName("an increased hold changes status and amount: one signal")
        void increasedHoldSignals() {
            lockReturns(goal(GoalStatus.OPEN, 600, 500, 3),
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID));

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            verifyContributorsSignals(1);
        }

        @Test
        @DisplayName("a rejected increase goes back to HELD: one signal")
        void rejectedIncreaseSignals() {
            lockReturns(goal(GoalStatus.OPEN, 600, 500, 3),
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID));

            handler.applyIncreaseResult(CONTRIBUTION_ID,
                    new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "saldo insuficiente"));

            verifyContributorsSignals(1);
        }

        @Test
        @DisplayName("a rejected first hold was never listed: no signal")
        void rejectedFirstHoldDoesNotSignal() {
            lockReturns(goal(GoalStatus.OPEN, 500, 300, 2),
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, rejected());

            verifyContributorsSignals(0);
        }

        @Test
        @DisplayName("a late first hold released from HOLD_REQUESTED was never listed: no signal")
        void lateCreatedHoldDoesNotSignal() {
            lockReturns(goal(GoalStatus.FAILED, 500, 300, 2),
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(LATE_HOLD_ID));

            verifyContributorsSignals(0);
        }

        @Test
        @DisplayName("a late increase released from INCREASE_REQUESTED leaves the list: one signal")
        void lateIncreaseSignals() {
            lockReturns(goal(GoalStatus.CANCELLED, 600, 500, 3),
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID));

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            verifyContributorsSignals(1);
        }

        @ParameterizedTest(name = "goal {0}")
        @EnumSource(value = GoalStatus.class, names = {"OPEN", "FAILED"})
        @DisplayName("a released HELD contribution leaves the list: one signal, whatever the goal status")
        void releasedContributionSignals(GoalStatus status) {
            lockReturns(goal(status, 500, 300, 2), contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID));

            handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID);

            verifyContributorsSignals(1);
        }

        @Test
        @DisplayName("an answer out of state changes nothing: no signal")
        void outOfStateDoesNotSignal() {
            lockReturns(goal(GoalStatus.OPEN, 500, 300, 2), contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            verifyContributorsSignals(0);
        }
    }

    @Nested
    @DisplayName("Hold answers run under the goal lock")
    class GoalLock {

        @Test
        @DisplayName("the goal is locked before the contribution is read")
        void goalIsLockedBeforeTheContributionIsRead() {
            lockReturns(goal(GoalStatus.OPEN, 500, 300, 2),
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            InOrder order = inOrder(contributionRepository, goalRepository);
            order.verify(contributionRepository).findGoalIdById(CONTRIBUTION_ID);
            order.verify(goalRepository).findByIdForUpdate(GOAL_ID);
            order.verify(contributionRepository).findById(CONTRIBUTION_ID);
        }

        @Test
        @DisplayName("an unknown contribution locks nothing and changes nothing")
        void unknownContributionLocksNothing() {
            when(contributionRepository.findGoalIdById(CONTRIBUTION_ID)).thenReturn(Optional.empty());

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            verifyNoInteractions(goalRepository);
            verify(contributionRepository, never()).findById(any());
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("a missing goal leaves the contribution unread")
        void missingGoalLeavesTheContributionUnread() {
            when(contributionRepository.findGoalIdById(CONTRIBUTION_ID)).thenReturn(Optional.of(GOAL_ID));
            when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.empty());

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            verify(contributionRepository, never()).findById(any());
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Created hold confirms the first contribution")
    class CreatedHold {

        @Test
        @DisplayName("HOLD_CREATED moves the contribution to HELD and confirms it with one more contributor")
        void createdHoldConfirmsTheFirstContribution() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null);
            lockReturns(goal, contribution);

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            assertContribution(contribution, GoalContributionStatus.HELD, 200, 0);
            assertThat(contribution.getHoldId()).isEqualTo(HOLD_ID);
            assertGoal(goal, 500, 500, 3);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("a retry after REJECTED keeps the previous hold id until the new one arrives, and counts once")
        void retryAfterRejectionCountsTheContributor() {
            GoalEntity goal = goal(GoalStatus.OPEN, 450, 300, 2);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 150, "h-old");
            lockReturns(goal, contribution);

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            assertContribution(contribution, GoalContributionStatus.HELD, 150, 0);
            assertThat(contribution.getHoldId()).isEqualTo(HOLD_ID);
            assertGoal(goal, 450, 450, 3);
        }

        @ParameterizedTest(name = "holdId \"{0}\"")
        @NullSource
        @ValueSource(strings = {"", "   "})
        @DisplayName("a HOLD_CREATED without a hold id changes nothing")
        void createdHoldWithoutHoldIdIsIgnored(String holdId) {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldResult(CONTRIBUTION_ID, granted(holdId)))
                    .doesNotThrowAnyException();

            assertContribution(contribution, GoalContributionStatus.HOLD_REQUESTED, 0, 200);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Increased hold confirms the increment")
    class IncreasedHold {

        @Test
        @DisplayName("HOLD_INCREASED confirms the increment without counting another contributor")
        void increasedHoldConfirmsTheIncrement() {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            assertContribution(contribution, GoalContributionStatus.HELD, 300, 0);
            assertThat(contribution.getHoldId()).isEqualTo(HOLD_ID);
            assertGoal(goal, 600, 600, 3);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("a HOLD_INCREASED without a total is read as the expected total")
        void missingTotalIsTheExpectedTotal() {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, null));

            assertContribution(contribution, GoalContributionStatus.HELD, 300, 0);
            assertGoal(goal, 600, 600, 3);
        }

        @Test
        @DisplayName("a total that does not match the expected one changes nothing")
        void mismatchedTotalIsIgnored() {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 350L));

            assertContribution(contribution, GoalContributionStatus.INCREASE_REQUESTED, 200, 100);
            assertGoal(goal, 600, 500, 3);
            verifyNoCommandNorTrigger();
        }

        @ParameterizedTest(name = "holdId \"{0}\"")
        @NullSource
        @ValueSource(strings = {"h-2"})
        @DisplayName("an increase of another hold changes nothing")
        void anotherHoldIsIgnored(String holdId) {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(holdId, 300L));

            assertContribution(contribution, GoalContributionStatus.INCREASE_REQUESTED, 200, 100);
            assertGoal(goal, 600, 500, 3);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Reaching the target triggers settlement")
    class TargetReached {

        @Test
        @DisplayName("the last created hold hands the goal to the settlement trigger and keeps it OPEN")
        void lastCreatedHoldTriggersSettlement() {
            GoalEntity goal = goal(GoalStatus.OPEN, 1000, 800, 4);
            lockReturns(goal, contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            verify(goalSettlementTrigger).onTargetReached(goal);
            assertGoal(goal, 1000, 1000, 5);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        }

        @Test
        @DisplayName("the last increased hold hands the goal to the settlement trigger")
        void lastIncreasedHoldTriggersSettlement() {
            GoalEntity goal = goal(GoalStatus.OPEN, 1000, 900, 4);
            lockReturns(goal, contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID));

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            verify(goalSettlementTrigger).onTargetReached(goal);
            assertGoal(goal, 1000, 1000, 4);
        }

        @Test
        @DisplayName("a goal still below its target is not handed to the trigger")
        void belowTargetDoesNotTrigger() {
            lockReturns(goal(GoalStatus.OPEN, 900, 600, 3),
                    contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null));

            handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID));

            verifyNoInteractions(goalSettlementTrigger);
        }
    }

    @Nested
    @DisplayName("Rejected hold gives the commitment back")
    class RejectedHold {

        @Test
        @DisplayName("a rejected first contribution is REJECTED and its amount is uncommitted")
        void rejectedFirstContributionIsUncommitted() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null);
            lockReturns(goal, contribution);

            handler.applyHoldResult(CONTRIBUTION_ID, rejected());

            assertContribution(contribution, GoalContributionStatus.REJECTED, 0, 0);
            assertGoal(goal, 300, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("a rejected increase keeps the previous total and uncommits the increment")
        void rejectedIncreaseKeepsThePreviousTotal() {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID,
                    new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "saldo insuficiente"));

            assertContribution(contribution, GoalContributionStatus.HELD, 200, 0);
            assertThat(contribution.getHoldId()).isEqualTo(HOLD_ID);
            assertGoal(goal, 500, 500, 3);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("a rejected increase records the rejected amount and Accounting's reason")
        void rejectedIncreaseRecordsTheRejection() {
            GoalEntity goal = goal(GoalStatus.OPEN, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID,
                    new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "saldo insuficiente"));

            assertThat(contribution.getLastRejectedIncreaseAmount()).isEqualByComparingTo("100");
            assertThat(contribution.getLastRejectedIncreaseReason()).isEqualTo("INSUFFICIENT_BALANCE");
            assertThat(contribution.getLastRejectedIncreaseAt()).isNotNull();
        }

        @ParameterizedTest(name = "goal {0}")
        @EnumSource(value = GoalStatus.class, names = {"FAILED", "CANCELLED", "FORFEITING"})
        @DisplayName("a rejection is applied whatever the goal's status")
        void rejectionAppliesWhenTheGoalIsClosed(GoalStatus status) {
            GoalEntity goal = goal(status, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null);
            lockReturns(goal, contribution);

            handler.applyHoldResult(CONTRIBUTION_ID, rejected());

            assertContribution(contribution, GoalContributionStatus.REJECTED, 0, 0);
            assertGoal(goal, 300, 300, 2);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Late hold is released and never charged")
    class LateHold {

        @ParameterizedTest(name = "goal {0}")
        @EnumSource(value = GoalStatus.class, names = {"FAILED", "CANCELLED", "FORFEITING", "SETTLING", "FUNDED"})
        @DisplayName("a HOLD_CREATED after the goal closed is RELEASED, uncommitted and released in Accounting")
        void lateCreatedHoldIsReleased(GoalStatus status) {
            GoalEntity goal = goal(status, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200, null);
            lockReturns(goal, contribution);

            handler.applyHoldResult(CONTRIBUTION_ID, granted(LATE_HOLD_ID));

            assertContribution(contribution, GoalContributionStatus.RELEASED, 200, 0);
            assertThat(contribution.getHoldId()).isEqualTo(LATE_HOLD_ID);
            assertGoal(goal, 300, 300, 2);
            assertThat(goal.getStatus()).isEqualTo(status);
            assertThat(verifyLateRelease().holdId()).isEqualTo(LATE_HOLD_ID);
            verifyNoInteractions(goalSettlementTrigger);
        }

        @ParameterizedTest(name = "goal {0}")
        @EnumSource(value = GoalStatus.class, names = {"FAILED", "CANCELLED"})
        @DisplayName("a HOLD_INCREASED after the goal failed or was cancelled releases the whole hold")
        void lateIncreaseOfAFailedGoalReleasesTheWholeHold(GoalStatus status) {
            GoalEntity goal = goal(status, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L));

            assertContribution(contribution, GoalContributionStatus.RELEASED, 300, 0);
            assertGoal(goal, 500, 500, 3);
            assertThat(verifyLateRelease().holdId()).isEqualTo(HOLD_ID);
            verifyNoInteractions(goalSettlementTrigger);
        }

        @ParameterizedTest(name = "goal {0}")
        @EnumSource(value = GoalStatus.class, names = {"SETTLING", "FORFEITING", "FUNDED"})
        @DisplayName("a HOLD_INCREASED while settling, forfeiting or funded changes nothing")
        void lateIncreaseOfASettlingGoalChangesNothing(GoalStatus status) {
            GoalEntity goal = goal(status, 600, 500, 3);
            GoalContributionEntity contribution =
                    contribution(GoalContributionStatus.INCREASE_REQUESTED, 200, 100, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 300L)))
                    .doesNotThrowAnyException();

            assertContribution(contribution, GoalContributionStatus.INCREASE_REQUESTED, 200, 100);
            assertGoal(goal, 600, 500, 3);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Out-of-order answers are ignored")
    class OutOfOrder {

        @ParameterizedTest(name = "contribution {0}")
        @EnumSource(value = GoalContributionStatus.class, names = {"HELD", "REJECTED", "INCREASE_REQUESTED",
            "RELEASED"})
        @DisplayName("a hold result for a contribution not in HOLD_REQUESTED changes nothing")
        void holdResultOutOfStateIsIgnored(GoalContributionStatus status) {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(status, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldResult(CONTRIBUTION_ID, granted(HOLD_ID)))
                    .doesNotThrowAnyException();
            assertThatCode(() -> handler.applyHoldResult(CONTRIBUTION_ID, rejected()))
                    .doesNotThrowAnyException();

            assertContribution(contribution, status, 100, 0);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @ParameterizedTest(name = "contribution {0}")
        @EnumSource(value = GoalContributionStatus.class, names = {"HELD", "HOLD_REQUESTED", "CHARGED"})
        @DisplayName("an increase result for a contribution not in INCREASE_REQUESTED changes nothing")
        void increaseResultOutOfStateIsIgnored(GoalContributionStatus status) {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(status, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyIncreaseResult(CONTRIBUTION_ID, increased(HOLD_ID, 100L)))
                    .doesNotThrowAnyException();
            assertThatCode(() -> handler.applyIncreaseResult(CONTRIBUTION_ID,
                    new BankHoldIncreaseResultDto.Rejected("HOLD_NOT_FOUND", null)))
                    .doesNotThrowAnyException();

            assertContribution(contribution, status, 100, 0);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Released and expired holds")
    class ReleasedAndExpired {

        @Test
        @DisplayName("HOLD_RELEASED on OPEN goal marks contribution as RELEASED and subtracts from goal")
        void holdReleased_onOpenGoal_marksReleased_andSubtractsFromGoal() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertGoal(goal, 400, 200, 1);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_EXPIRED on OPEN goal marks contribution as RELEASED and subtracts from goal")
        void holdExpired_onOpenGoal_marksReleased_andSubtractsFromGoal() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldExpired(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertGoal(goal, 400, 200, 1);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_RELEASED on SETTLING goal preserves status and subtracts amounts")
        void holdReleased_onSettlingGoal_preservesStatus_andSubtracts() {
            GoalEntity goal = goal(GoalStatus.SETTLING, 500, 500, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 200, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.SETTLING);
            assertGoal(goal, 300, 300, 1);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_EXPIRED on FORFEITING goal preserves status and subtracts amounts")
        void holdExpired_onForfeitingGoal_preservesStatus_andSubtracts() {
            GoalEntity goal = goal(GoalStatus.FORFEITING, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldExpired(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.FORFEITING);
            assertGoal(goal, 400, 200, 1);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_RELEASED on FAILED goal only marks contribution as RELEASED")
        void holdReleased_onFailedGoal_onlyMarksContributionReleased() {
            GoalEntity goal = goal(GoalStatus.FAILED, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.FAILED);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_EXPIRED on CANCELLED goal only marks contribution as RELEASED")
        void holdExpired_onCancelledGoal_onlyMarksContributionReleased() {
            GoalEntity goal = goal(GoalStatus.CANCELLED, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldExpired(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.CANCELLED);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_RELEASED on already RELEASED contribution is ignored idempotently")
        void holdReleased_alreadyReleased_isIgnored() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.RELEASED, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_EXPIRED on already CHARGED contribution is ignored idempotently")
        void holdExpired_alreadyCharged_isIgnored() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.CHARGED, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldExpired(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_RELEASED with mismatched holdId is ignored")
        void holdReleased_mismatchedHoldId_isIgnored() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, "different-hold-id"))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.HELD);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("HOLD_RELEASED on contribution not in HELD or RELEASED is ignored")
        void holdReleased_nonHeldStatus_isIgnored() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 100, HOLD_ID);
            lockReturns(goal, contribution);

            assertThatCode(() -> handler.applyHoldReleased(CONTRIBUTION_ID, HOLD_ID))
                    .doesNotThrowAnyException();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
            assertGoal(goal, 500, 300, 2);
            verifyNoCommandNorTrigger();
        }
    }

    @Nested
    @DisplayName("Release rejected because Accounting already released the hold (#357, Task #14266)")
    class ReleaseRejected {

        @Test
        @DisplayName("INVALID_HOLD_STATE on a cancelled goal is applied as released")
        void invalidHoldState_onCancelledGoal_marksReleased() {
            GoalEntity goal = goal(GoalStatus.CANCELLED, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThat(handler.applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "INVALID_HOLD_STATE")).isTrue();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.CANCELLED);
            verifyNoCommandNorTrigger();
        }

        @Test
        @DisplayName("INVALID_HOLD_STATE for a contribution already released is acknowledged")
        void invalidHoldState_onAlreadyReleased_isAcknowledged() {
            GoalEntity goal = goal(GoalStatus.CANCELLED, 0, 0, 0);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.RELEASED, 0, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThat(handler.applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "INVALID_HOLD_STATE")).isTrue();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
        }

        @Test
        @DisplayName("INVALID_HOLD_STATE on a goal that is not cancelled is not treated as released")
        void invalidHoldState_onOpenGoal_isNotApplied() {
            GoalEntity goal = goal(GoalStatus.OPEN, 500, 300, 2);
            GoalContributionEntity contribution = contribution(GoalContributionStatus.HELD, 100, 0, HOLD_ID);
            lockReturns(goal, contribution);

            assertThat(handler.applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "INVALID_HOLD_STATE")).isFalse();

            assertThat(contribution.getStatus()).isEqualTo(GoalContributionStatus.HELD);
            assertGoal(goal, 500, 300, 2);
        }

        @Test
        @DisplayName("Any other reason is not treated as released, and nothing is read")
        void otherReason_isNotApplied() {
            assertThat(handler.applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "HOLD_NOT_FOUND")).isFalse();

            verifyNoInteractions(contributionRepository, goalRepository);
        }
    }
}
