package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalRecoveryService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

/**
 * End-to-end acceptance tests for collective goal closure, failure,
 * cancellation, and recovery (US-9475 T06 / Taiga task #9546):
 * <ul>
 *     <li>REFUND with 2 contributions: FAILED + 2 releases -> RELEASED.</li>
 *     <li>FORFEIT: FORFEITING -> GOAL_FORFEITED -> FAILED + CHARGED;
 *         rejection with retry.</li>
 *     <li>Cancel FORFEIT refunds without loss; cancel FUNDED -> 409.</li>
 *     <li>Overdue goal without contributions -> FAILED without commands.</li>
 *     <li>Two concurrent sweeps on the same goal -> single closure.</li>
 *     <li>Late hold arriving after FAILED -> released as late.</li>
 *     <li>Recovery after restart: SETTLING and FORFEITING resend their
 *         settlement with the timed-out correlation id, without duplicate
 *         deliveries.</li>
 * </ul>
 *
 * <p>Every seeded contribution holds real coins in {@code MockBankBalances},
 * so a release must give them back and a forfeit must keep them debited.
 */
@DisplayName("US-9475 T06: tests de cierre, fallo, cancelación y recuperación")
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class GoalClosureLifecycleAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_G11_LIFECYCLE";
    private static final String PROFESSOR_ID = TestUsers.id("PROF_G11_LIFECYCLE");
    private static final String HOLD_RELEASE_REQUESTED = "HOLD_RELEASE_REQUESTED";
    private static final String COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";
    private static final String ERROR_GOAL_NOT_OPEN = "goal-not-open";
    private static final long INITIAL_BALANCE = 1000L;

    @MockitoSpyBean
    private GoalClosureService goalClosureService;

    @Autowired
    private GoalRecoveryService goalRecoveryService;

    @Autowired
    private GoalNotificationRepository goalNotificationRepository;

    @MockitoSpyBean
    private OrderEventPublisher orderEventPublisher;

    /**
     * Gates of the held-back forfeit confirmations, opened after each test.
     */
    private final List<CountDownLatch> confirmationGates = new ArrayList<>();

    /**
     * Forfeit confirmations of the mock bank waiting at a gate or still running.
     */
    private final AtomicInteger confirmationsInFlight = new AtomicInteger();

    /**
     * Opens every held-back confirmation and waits until they all finished,
     * so none writes over the rows the support cleanup deletes.
     */
    @AfterEach
    void releaseHeldBackConfirmations() {
        confirmationGates.forEach(CountDownLatch::countDown);
        await().atMost(WAIT).until(() -> confirmationsInFlight.get() == 0);
    }

    /**
     * Holds back every forfeit confirmation the mock bank answers until the
     * returned gate is opened, then applies it for real. The gate is also
     * opened after the test. It waits before the collective purchase handler
     * (US-9474 T02), which locks the goal, so a direct call is not blocked.
     *
     * @return the gate to open
     */
    private CountDownLatch holdBackForfeitConfirmations() {
        CountDownLatch gate = new CountDownLatch(1);
        confirmationGates.add(gate);
        doAnswer(invocation -> {
            EventEnvelope<?> answer = invocation.getArgument(0);
            if (!AccountingCollectivePurchaseEventHandler.EVENT_TYPE_CONFIRMED.equals(answer.eventType())) {
                return invocation.callRealMethod();
            }
            confirmationsInFlight.incrementAndGet();
            try {
                assertThat(gate.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("the gate is opened").isTrue();
                return invocation.callRealMethod();
            } finally {
                confirmationsInFlight.decrementAndGet();
            }
        }).when(collectivePurchaseEventHandler).handle(any());
        return gate;
    }

    private Long createCustomGoal(GoalFailurePolicy failurePolicy, GoalStatus status,
            LocalDateTime closesAt, long target, long committed) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva lifecycle")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(BigDecimal.valueOf(target))
                .committedAmount(BigDecimal.valueOf(committed))
                .confirmedAmount(BigDecimal.valueOf(committed))
                .contributorsCount(committed > 0 ? 1 : 0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(failurePolicy)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .build();
        Long id = goalRepository.save(goal).getId();
        goalIds.add(id);
        return id;
    }

    private GoalContributionEntity seedHeldContribution(Long goalId, String studentId,
            long amount, String holdId) {
        mockBankBalances.setBalance(studentId, COURSE_ID, BigDecimal.valueOf(INITIAL_BALANCE));
        assertThat(mockBankBalances.tryReserve(holdId, studentId, COURSE_ID, BigDecimal.valueOf(amount)))
                .as("the bank grants the hold").isTrue();
        assertBalance(studentId, INITIAL_BALANCE - amount);
        return goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(holdId)
                .confirmedAmount(BigDecimal.valueOf(amount))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());
    }

    private void assertBalance(String studentId, long expected) {
        assertThat(mockBankBalances.balanceOf(studentId, COURSE_ID)).as("balance of " + studentId)
                .hasValueSatisfying(balance -> assertThat(balance).isEqualByComparingTo(BigDecimal.valueOf(expected)));
    }

    private List<OutboxEventEntity> confirmCommandsOf(Long goalId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType())
                        && goalId.equals(row.getAggregateId())
                        && COLLECTIVE_CONFIRM.equals(row.getEventType()))
                .toList();
    }

    private UUID seedTimedOutConfirm(GoalEntity goal) {
        UUID eventId = UUID.randomUUID();
        outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(eventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(goal.getId())
                .messageKey(goal.getCourseId() + ":" + goal.bankOrderId())
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)
                .payload("{}")
                .createdAt(Instant.now().minus(Duration.ofMinutes(15)))
                .processed(true)
                .build());
        return eventId;
    }

    @Test
    @DisplayName("REFUND con 2 aportes: FAILED + 2 HOLD_RELEASE_REQUESTED "
            + "(COLLECTIVE_GOAL_NOT_REACHED) -> 2 RELEASED")
    void refundWithTwoContributions_shouldFailGoal_emitReleaseRequests_andReachReleased() {
        Long goalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().minusMinutes(5), 1000, 500);

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-ref-1-" + UUID.randomUUID();
        String holdId2 = "hld-ref-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 200, holdId1);
        GoalContributionEntity c2 = seedHeldContribution(goalId, student2, 300, holdId2);

        goalClosureService.closeOverdueGoals();

        GoalEntity closedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(closedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);

        List<OutboxEventEntity> releaseCommands = outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && (c1.getId().equals(row.getAggregateId()) || c2.getId().equals(row.getAggregateId()))
                        && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .toList();

        assertThat(releaseCommands).hasSize(2);
        for (OutboxEventEntity cmd : releaseCommands) {
            assertThat(cmd.getPayload()).contains(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED.name());
        }

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        awaitStatus(c2.getId(), GoalContributionStatus.RELEASED);
        assertBalance(student1, INITIAL_BALANCE);
        assertBalance(student2, INITIAL_BALANCE);
        assertThat(mockBankBalances.amountOf(holdId1)).isEmpty();
        assertThat(mockBankBalances.amountOf(holdId2)).isEmpty();
    }

    @Test
    @DisplayName("FORFEIT: FORFEITING -> cobro GOAL_FORFEITED -> FAILED + CHARGED")
    void forfeitWithHeldContributions_shouldTransitionToForfeiting_emitCollectiveConfirm_andComplete() {
        Long goalId = createCustomGoal(GoalFailurePolicy.FORFEIT, GoalStatus.OPEN,
                LocalDateTime.now().minusMinutes(5), 1000, 400);

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-forfeit-1-" + UUID.randomUUID();
        String holdId2 = "hld-forfeit-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 150, holdId1);
        GoalContributionEntity c2 = seedHeldContribution(goalId, student2, 250, holdId2);

        goalClosureService.closeOverdueGoals();

        List<OutboxEventEntity> confirmCommands = confirmCommandsOf(goalId);

        assertThat(confirmCommands).hasSize(1);
        OutboxEventEntity confirmEvent = confirmCommands.get(0);
        assertThat(confirmEvent.getPayload()).contains(GoalSettlementType.GOAL_FORFEITED.name());
        assertThat(confirmEvent.getPayload()).contains(holdId1);
        assertThat(confirmEvent.getPayload()).contains(holdId2);
        assertThat(confirmEvent.getPayload()).contains("400");

        await().atMost(WAIT).untilAsserted(() -> {
            GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
            assertThat(goal.getStatus()).isEqualTo(GoalStatus.FAILED);
        });

        awaitStatus(c1.getId(), GoalContributionStatus.CHARGED);
        awaitStatus(c2.getId(), GoalContributionStatus.CHARGED);
        assertThat(mockBankBalances.amountOf(holdId1)).as("hold 1 is charged, not pending").isEmpty();
        assertThat(mockBankBalances.amountOf(holdId2)).as("hold 2 is charged, not pending").isEmpty();
        assertBalance(student1, INITIAL_BALANCE - 150);
        assertBalance(student2, INITIAL_BALANCE - 250);
    }

    @Test
    @DisplayName("FORFEIT: rechazo con reintento recalcula aportes vigentes o falla si no quedan")
    void forfeitRejection_shouldRecalculateAndRedispatch_orFailWhenNoHoldsRemain() {
        Long goalId = createCustomGoal(GoalFailurePolicy.FORFEIT, GoalStatus.FORFEITING,
                LocalDateTime.now().minusMinutes(5), 1000, 300);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-rej-1-" + UUID.randomUUID();
        String holdId2 = "hld-rej-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 100, holdId1);
        GoalContributionEntity c2 = seedHeldContribution(goalId, student2, 200, holdId2);
        holdBackForfeitConfirmations();

        mockBankBalances.release(holdId1);
        c1.markReleased();
        goalContributionRepository.saveAndFlush(c1);

        goalClosureService.applyForfeitRejected(goal.getGoalRef(), "STUDENT_UNENROLLED");
        await().atMost(WAIT).until(() -> confirmationsInFlight.get() == 1);

        GoalEntity afterRejection = goalRepository.findById(goalId).orElseThrow();
        assertThat(afterRejection.getStatus()).isEqualTo(GoalStatus.FORFEITING);
        assertThat(contribution(c2.getId()).getStatus()).isEqualTo(GoalContributionStatus.HELD);

        List<OutboxEventEntity> retriedEvents = confirmCommandsOf(goalId);
        assertThat(retriedEvents).hasSize(1);
        OutboxEventEntity retried = retriedEvents.get(0);
        assertThat(retried.getPayload()).contains(holdId2);
        assertThat(retried.getPayload()).doesNotContain(holdId1);
        assertThat(retried.getPayload()).contains("200");

        mockBankBalances.release(holdId2);
        GoalContributionEntity lostHold = contribution(c2.getId());
        lostHold.markReleased();
        goalContributionRepository.saveAndFlush(lostHold);

        goalClosureService.applyForfeitRejected(goal.getGoalRef(), "ALL_HOLDS_LOST");

        GoalEntity failedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(failedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);
    }

    @Test
    @DisplayName("FORFEIT: TECHNICAL_FAILURE se reintenta hasta el tope y después devuelve los aportes (#374)")
    void forfeitTechnicalFailure_shouldRetryUpToTheCap_thenFailAndReleaseHolds() {
        Long goalId = createCustomGoal(GoalFailurePolicy.FORFEIT, GoalStatus.FORFEITING,
                LocalDateTime.now().minusMinutes(5), 1000, 100);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        String holdId = "hld-cap-" + UUID.randomUUID();
        GoalContributionEntity held = seedHeldContribution(goalId, newStudent(), 100, holdId);
        UUID settlementCharge = seedTimedOutConfirm(goal);
        // The mock bank waits before charging, so no answer arrives meanwhile.
        holdBackCollectiveAnswers();

        for (int attempt = 1; attempt <= GoalProperties.DEFAULT_SETTLEMENT_MAX_ATTEMPTS; attempt++) {
            goalClosureService.applyForfeitRejected(goal.getGoalRef(), "TECHNICAL_FAILURE");
            assertThat(goalRepository.findById(goalId).orElseThrow().getStatus())
                    .as("still forfeiting after rejection " + attempt).isEqualTo(GoalStatus.FORFEITING);
        }
        assertThat(confirmCommandsOf(goalId)).as("the settlement charge is not counted")
                .filteredOn(row -> !settlementCharge.equals(row.getId()))
                .hasSize(GoalProperties.DEFAULT_SETTLEMENT_MAX_ATTEMPTS)
                .allSatisfy(row -> assertThat(row.getPayload()).contains(GoalSettlementType.GOAL_FORFEITED.name()));

        goalClosureService.applyForfeitRejected(goal.getGoalRef(), "TECHNICAL_FAILURE");

        assertThat(goalRepository.findById(goalId).orElseThrow().getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(confirmCommandsOf(goalId)).as("no charge after the cap")
                .hasSize(GoalProperties.DEFAULT_SETTLEMENT_MAX_ATTEMPTS + 1);
        assertThat(outboxEventRepository.findAll()).filteredOn(row ->
                        OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                                && held.getId().equals(row.getAggregateId())
                                && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .singleElement()
                .satisfies(row -> assertThat(row.getPayload())
                        .contains(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED.name()));

        assertThat(goalNotificationRepository.findByGoalId(goalId))
                .filteredOn(n -> n.getEventType() == GoalNotificationType.COLLECTIVE_GOAL_FAILED)
                .singleElement()
                .satisfies(n -> assertThat(n.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED));
    }

    @Test
    @DisplayName("Cancelar FORFEIT devuelve todo; cancelar FUNDED -> 409")
    void cancellation_forfeitReturnsAllWithoutLoss_andFundedReturns409() {
        Long forfeitGoalId = createCustomGoal(GoalFailurePolicy.FORFEIT, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 1000, 300);

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-cancel-1-" + UUID.randomUUID();
        String holdId2 = "hld-cancel-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(forfeitGoalId, student1, 100, holdId1);
        GoalContributionEntity c2 = seedHeldContribution(forfeitGoalId, student2, 200, holdId2);

        ResponseEntity<String> cancelResponse = cancelGoal(COURSE_ID, forfeitGoalId, PROFESSOR_ID);
        assertThat(cancelResponse.getStatusCode().value()).isEqualTo(200);
        assertThat(json(cancelResponse).path("status").asString()).isEqualTo(GoalStatus.CANCELLED.name());

        GoalEntity cancelledGoal = goalRepository.findById(forfeitGoalId).orElseThrow();
        assertThat(cancelledGoal.getStatus()).isEqualTo(GoalStatus.CANCELLED);

        List<OutboxEventEntity> cancelReleases = outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && (c1.getId().equals(row.getAggregateId()) || c2.getId().equals(row.getAggregateId()))
                        && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .toList();

        assertThat(cancelReleases).hasSize(2);
        for (OutboxEventEntity cmd : cancelReleases) {
            assertThat(cmd.getPayload()).contains(BankHoldReleaseReason.COLLECTIVE_CANCELLED.name());
        }

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        awaitStatus(c2.getId(), GoalContributionStatus.RELEASED);
        assertBalance(student1, INITIAL_BALANCE);
        assertBalance(student2, INITIAL_BALANCE);

        Long fundedGoalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.FUNDED,
                LocalDateTime.now().plusDays(2), 500, 500);

        ResponseEntity<String> fundedCancel = cancelGoal(COURSE_ID, fundedGoalId, PROFESSOR_ID);
        assertError(fundedCancel, 409, ERROR_GOAL_NOT_OPEN);
    }

    @Test
    @DisplayName("Meta vencida sin aportes -> FAILED sin comandos")
    void overdueGoalWithoutContributions_shouldTransitionToFailedWithoutCommands() {
        Long goalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().minusMinutes(10), 1000, 0);

        int outboxCountBefore = outboxEventRepository.findAll().size();

        goalClosureService.closeOverdueGoals();

        GoalEntity closedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(closedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);

        List<OutboxEventEntity> goalEvents = outboxEventRepository.findAll().stream()
                .filter(row -> (OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType())
                        && goalId.equals(row.getAggregateId()))
                        || (OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && goalId.equals(row.getAggregateId())))
                .toList();
        assertThat(goalEvents).isEmpty();
        assertThat(outboxEventRepository.findAll().size()).isEqualTo(outboxCountBefore);
    }

    @Test
    @DisplayName("Dos ejecuciones concurrentes del job sobre la misma meta -> un solo cierre")
    void concurrentSweeps_shouldCloseGoalExactlyOnce_andSkipConflictWithoutError() throws Exception {
        Long goalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().minusMinutes(10), 1000, 0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);

        Callable<Boolean> sweep1 = () -> {
            startGate.await(10, TimeUnit.SECONDS);
            goalClosureService.closeOverdueGoals();
            return true;
        };

        Callable<Boolean> sweep2 = () -> {
            startGate.await(10, TimeUnit.SECONDS);
            goalClosureService.closeOverdueGoals();
            return true;
        };

        Future<Boolean> f1 = pool.submit(sweep1);
        Future<Boolean> f2 = pool.submit(sweep2);

        startGate.countDown();

        assertThat(f1.get(10, TimeUnit.SECONDS)).isTrue();
        assertThat(f2.get(10, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        GoalEntity closedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(closedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(closedGoal.getVersion()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Hold tardío tras FAILED -> liberado con COLLECTIVE_LATE_CONTRIBUTION")
    void lateHold_afterGoalFailed_shouldBeReleasedWithCollectiveLateContribution() {
        Long goalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.FAILED,
                LocalDateTime.now().minusMinutes(10), 1000, 0);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.setCommittedAmount(new BigDecimal("100.00"));
        goal.setConfirmedAmount(BigDecimal.ZERO);
        goalRepository.saveAndFlush(goal);

        String student = newStudent();
        String lateHoldId = "hld-late-" + UUID.randomUUID();

        GoalContributionEntity inFlight = goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(student)
                .confirmedAmount(BigDecimal.ZERO)
                .pendingAmount(new BigDecimal("100.00"))
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());

        goalHoldEventHandler.applyHoldResult(inFlight.getId(),
                new BankHoldResultDto.Granted(UUID.randomUUID().toString(), lateHoldId,
                        Instant.now().plusSeconds(300)));

        GoalContributionEntity updated = goalContributionRepository.findById(inFlight.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);

        List<OutboxEventEntity> lateReleases = outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && inFlight.getId().equals(row.getAggregateId())
                        && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .toList();

        assertThat(lateReleases).hasSize(1);
        assertThat(lateReleases.get(0).getPayload())
                .contains(BankHoldReleaseReason.COLLECTIVE_LATE_CONTRIBUTION.name());
        assertThat(lateReleases.get(0).getPayload()).contains(lateHoldId);
    }

    @Test
    @DisplayName("Recuperación tras reinicio: reenvía SETTLING y FORFEITING con su correlation id, sin duplicados")
    void recoveryAfterRestart_recoversSettlingForfeitingAndReleases_withoutDuplicates() {
        Long forfeitingGoalId = createCustomGoal(GoalFailurePolicy.FORFEIT, GoalStatus.FORFEITING,
                LocalDateTime.now().minusDays(1), 1000, 200);
        GoalEntity forfeitingGoal = goalRepository.findById(forfeitingGoalId).orElseThrow();
        String forfeitStudent = newStudent();
        String fHold = "hld-rec-forfeit-" + UUID.randomUUID();
        GoalContributionEntity forfeitContribution =
                seedHeldContribution(forfeitingGoalId, forfeitStudent, 200, fHold);
        UUID forfeitConfirmId = seedTimedOutConfirm(forfeitingGoal);

        Long settlingGoalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.SETTLING,
                LocalDateTime.now().minusDays(1), 300, 300);
        GoalEntity settlingGoal = goalRepository.findById(settlingGoalId).orElseThrow();
        String sHold = "hld-rec-settle-" + UUID.randomUUID();
        seedHeldContribution(settlingGoalId, newStudent(), 300, sHold);
        UUID settleConfirmId = seedTimedOutConfirm(settlingGoal);

        Long failedGoalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.FAILED,
                LocalDateTime.now().minusDays(1), 1000, 150);
        String failedStudent = newStudent();
        String pendingHold = "hld-rec-pending-" + UUID.randomUUID();
        GoalContributionEntity heldInFailed = seedHeldContribution(failedGoalId, failedStudent, 150, pendingHold);

        Long fundedGoalId = createCustomGoal(GoalFailurePolicy.REFUND, GoalStatus.FUNDED,
                LocalDateTime.now().minusDays(1), 100, 100);
        GoalEntity fundedGoal = goalRepository.findById(fundedGoalId).orElseThrow();
        fundedGoal.setBenefitType(GoalBenefitType.ITEM);
        fundedGoal.setItemType(ItemType.SHIELD);
        fundedGoal.setItemName("Aegis of Valor");
        fundedGoal.setItemConfiguration("{\"charges\":5,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}");
        fundedGoal.setExternalBenefitTitle(null);
        goalRepository.saveAndFlush(fundedGoal);

        GoalContributionEntity chargedContribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(fundedGoalId)
                .studentId(newStudent())
                .holdId("hld-rec-charged-" + UUID.randomUUID())
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        goalContributionRepository.saveAndFlush(chargedContribution);

        goalRecoveryService.recoverGoals();

        assertResentConfirm(forfeitingGoalId, forfeitConfirmId, GoalSettlementType.GOAL_FORFEITED, fHold);
        assertResentConfirm(settlingGoalId, settleConfirmId, GoalSettlementType.GOAL_REACHED, sHold);

        await().atMost(WAIT).untilAsserted(() -> assertThat(goalRepository.findById(forfeitingGoalId)
                .orElseThrow().getStatus()).isEqualTo(GoalStatus.FAILED));
        awaitStatus(forfeitContribution.getId(), GoalContributionStatus.CHARGED);
        assertBalance(forfeitStudent, INITIAL_BALANCE - 200);
        await().atMost(WAIT).until(() -> mockBankBalances.amountOf(sHold).isEmpty());

        List<OutboxEventEntity> releaseEvents = outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && heldInFailed.getId().equals(row.getAggregateId())
                        && HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .toList();
        assertThat(releaseEvents).hasSize(1);
        assertThat(releaseEvents.get(0).getPayload())
                .contains(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED.name());
        awaitStatus(heldInFailed.getId(), GoalContributionStatus.RELEASED);
        assertBalance(failedStudent, INITIAL_BALANCE);

        verify(orderEventPublisher, atLeastOnce()).publish(any(), any(SagaRouting.class), any());
        assertThat(contribution(chargedContribution.getId()).getItemStatus())
                .isNotEqualTo(GoalItemDeliveryStatus.PENDING);

        int outboxCountAfterFirstPass = outboxEventRepository.findAll().size();
        Instant forfeitResentAt = outboxEventRepository.findById(forfeitConfirmId).orElseThrow().getCreatedAt();
        Instant settleResentAt = outboxEventRepository.findById(settleConfirmId).orElseThrow().getCreatedAt();
        goalRecoveryService.recoverGoals();
        assertThat(outboxEventRepository.findAll().size()).isEqualTo(outboxCountAfterFirstPass);
        assertThat(outboxEventRepository.findById(forfeitConfirmId).orElseThrow().getCreatedAt())
                .as("the forfeit settlement is not sent again").isEqualTo(forfeitResentAt);
        assertThat(outboxEventRepository.findById(settleConfirmId).orElseThrow().getCreatedAt())
                .as("the reached settlement is not sent again").isEqualTo(settleResentAt);
    }

    /**
     * Asserts that recovery resent a goal's settlement on the row of the
     * timed-out command, reusing its id as correlation id, with the held hold.
     *
     * @param goalId the goal
     * @param timedOutId id of the timed-out command, also its correlation id
     * @param settlement expected settlement type
     * @param holdId hold the settlement must carry
     */
    private void assertResentConfirm(Long goalId, UUID timedOutId, GoalSettlementType settlement, String holdId) {
        List<OutboxEventEntity> confirms = confirmCommandsOf(goalId);
        assertThat(confirms).as("a single settlement command of goal " + goalId).hasSize(1);
        OutboxEventEntity resent = confirms.get(0);
        assertThat(resent.getId()).isEqualTo(timedOutId);
        assertThat(resent.getCreatedAt()).isAfter(Instant.now().minus(Duration.ofMinutes(1)));
        assertThat(resent.getPayload())
                .doesNotContain("correlation_id")
                .contains(settlement.name())
                .contains(holdId);
    }
}
