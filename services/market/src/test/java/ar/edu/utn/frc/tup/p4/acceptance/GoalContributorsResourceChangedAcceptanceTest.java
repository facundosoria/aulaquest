package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * tpi-market#445 end to end with the mock bank: the {@code RESOURCE_CHANGED}
 * rows of {@code market.goal-contributors} that the contributions of a goal
 * leave in the outbox, one per transaction that changes the staff
 * contributors table, none for the moves that table never shows.
 */
@DisplayName("tpi-market#445: market.goal-contributors de punta a punta")
class GoalContributorsResourceChangedAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_445_PUSH";

    @Autowired
    private GoalClosureService goalClosureService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUpSignals() {
        outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(row.getAggregateType())
                        && goalIds.contains(row.getAggregateId()))
                .toList());
    }

    @Test
    @DisplayName("el pedido del hold no emite; la confirmación y cada aumento pedido y confirmado emiten una vez")
    void requestConfirmAndIncrease_signalEachListedChange() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(500));
        CountDownLatch gate = holdBackBankAnswers();

        Long contributionId = json(contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString()))
                .path("contribution_id").asLong();
        assertThat(signals(goalId)).as("HOLD_REQUESTED is not listed").isEmpty();
        gate.countDown();
        awaitStatus(contributionId, GoalContributionStatus.HELD);
        await().atMost(WAIT).untilAsserted(() -> assertThat(signals(goalId)).hasSize(1));

        contribute(COURSE_ID, goalId, student, 100, UUID.randomUUID().toString());

        await().atMost(WAIT).untilAsserted(() -> assertThat(contribution(contributionId).getConfirmedAmount())
                .isEqualByComparingTo("300"));
        await().atMost(WAIT).untilAsserted(() -> assertThat(signals(goalId))
                .as("HELD, INCREASE_REQUESTED and HELD again").hasSize(3).allSatisfy(row -> assertSignal(row, goalId)));
    }

    @Test
    @DisplayName("un primer hold rechazado nunca se listó: no emite")
    void rejectedFirstHold_doesNotSignal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.ZERO);

        Long contributionId = json(contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString()))
                .path("contribution_id").asLong();

        awaitStatus(contributionId, GoalContributionStatus.REJECTED);
        assertThat(signals(goalId)).isEmpty();
    }

    @Test
    @DisplayName("un hold tardío liberado desde HOLD_REQUESTED nunca se listó: no emite")
    void lateFirstHoldReleased_doesNotSignal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(500));
        CountDownLatch gate = holdBackBankAnswers();

        Long contributionId = json(contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString()))
                .path("contribution_id").asLong();
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.fail();
        goalRepository.save(goal);
        gate.countDown();

        awaitStatus(contributionId, GoalContributionStatus.RELEASED);
        assertThat(signals(goalId)).isEmpty();
    }

    @Test
    @DisplayName("el cobro colectivo de una meta alcanzada emite una sola vez para todos los aportantes")
    void collectiveCharge_signalsOnceForTheBatch() {
        Long goalId = freeGoal(COURSE_ID, 600, 0, null);
        Long first = heldContributions(goalId, 1, 300).get(0);
        answerCollectiveCharges();
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(300));
        Long second = json(contribute(COURSE_ID, goalId, student, 300, UUID.randomUUID().toString()))
                .path("contribution_id").asLong();

        await().atMost(WAIT).untilAsserted(() -> assertThat(goalRepository.findById(goalId).orElseThrow()
                .getStatus()).isEqualTo(GoalStatus.FUNDED));
        List.of(first, second).forEach(id ->
                assertThat(contribution(id).getStatus()).isEqualTo(GoalContributionStatus.CHARGED));
        assertThat(signals(goalId)).as("two confirmations and one collective charge").hasSize(3);
    }

    @Test
    @DisplayName("el forfeit confirmado con N aportantes emite una sola vez; un rollback no deja fila")
    void forfeit_signalsOnce_andARollbackLeavesNone() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        List<Long> contributions = heldContributions(goalId, 3, 200);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.setOnFailure(GoalFailurePolicy.FORFEIT);
        goal.startForfeiting();
        goalRepository.save(goal);
        UUID goalRef = goal.getGoalRef();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            goalClosureService.applyForfeitConfirmed(goalRef);
            status.setRollbackOnly();
        });
        contributions.forEach(id -> assertThat(contribution(id).getStatus()).isEqualTo(GoalContributionStatus.HELD));
        assertThat(signals(goalId)).as("only the three confirmations").hasSize(3);

        goalClosureService.applyForfeitConfirmed(goalRef);

        contributions.forEach(id -> assertThat(contribution(id).getStatus()).isEqualTo(GoalContributionStatus.CHARGED));
        assertThat(signals(goalId)).as("one more for the whole forfeit").hasSize(4);
    }

    /**
     * Gets {@code count} students a HELD contribution of {@code amount} each.
     */
    private List<Long> heldContributions(Long goalId, int count, long amount) {
        List<Long> ids = new java.util.ArrayList<>();
        for (int index = 0; index < count; index++) {
            String student = newStudent();
            mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(amount));
            Long id = json(contribute(COURSE_ID, goalId, student, amount, UUID.randomUUID().toString()))
                    .path("contribution_id").asLong();
            awaitStatus(id, GoalContributionStatus.HELD);
            ids.add(id);
        }
        await().atMost(WAIT).untilAsserted(() -> assertThat(signals(goalId)).hasSize(count));
        return ids;
    }

    private List<OutboxEventEntity> signals(Long goalId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(row.getAggregateType()))
                .filter(row -> goalId.equals(row.getAggregateId()))
                .filter(row -> row.getPayload().contains("\"resource\":\"market.goal-contributors\""))
                .toList();
    }

    private static void assertSignal(OutboxEventEntity row, Long goalId) {
        assertThat(row.getMessageKey()).isEqualTo(COURSE_ID);
        assertThat(row.getTopic()).isEqualTo("market.events");
        assertThat(row.getPayload()).contains("\"course_id\":\"" + COURSE_ID + "\"",
                "\"goal_id\":\"" + goalId + "\"", "\"audience\":\"course_staff\"");
    }
}
