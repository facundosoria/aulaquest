package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * US-9474 T01: the start of a goal's settlement, end to end with the mock
 * bank. The hold that completes the target, or the professor lowering the
 * target to the confirmed amount, moves the goal to {@code SETTLING} and
 * writes one {@code COLLECTIVE_PURCHASE_CONFIRM_REQUESTED} for the goal,
 * keyed {@code course_id:order_id}; a settling goal takes no contribution.
 */
@DisplayName("US-9474 T01: inicio de la liquidación de la meta, de punta a punta")
class GoalSettlementStartAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_9474_T01";

    private static final String COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";

    @Test
    @DisplayName("El último hold confirmado pasa la meta a SETTLING, pide el cobro en lote y un aporte nuevo "
            + "recibe goal-not-open")
    void lastHoldStartsTheSettlement() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String first = newStudent();
        String last = newStudent();
        String late = newStudent();
        mockBankBalances.setBalance(first, COURSE_ID, BigDecimal.valueOf(1000));
        mockBankBalances.setBalance(last, COURSE_ID, BigDecimal.valueOf(1000));
        mockBankBalances.setBalance(late, COURSE_ID, BigDecimal.valueOf(1000));

        Long firstId = held(goalId, first, 800);
        Long lastId = held(goalId, last, 400);

        awaitSettling(goalId);
        assertGoal(goalId, 1200, 1200, 2);
        String key = collectiveKeyOf(goalId);
        String orderId = key.substring(COURSE_ID.length() + 1);
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).singleElement().satisfies(command -> {
            assertThat(command.getMessageKey()).isEqualTo(key);
            assertThat(command.getPayload())
                    .contains("\"order_id\":\"" + orderId + "\"")
                    .contains("\"course_id\":\"" + COURSE_ID + "\"")
                    .contains(contribution(firstId).getHoldId())
                    .contains(contribution(lastId).getHoldId())
                    .contains("\"settlement\":\"GOAL_REACHED\"");
        });

        ResponseEntity<String> refused = contribute(COURSE_ID, goalId, late, 100, UUID.randomUUID().toString());

        assertError(refused, 409, "goal-not-open");
        assertThat(contributionsOf(goalId)).hasSize(2);
        assertThat(holdCommandsOf(goalId)).hasSize(2);
    }

    @Test
    @DisplayName("Bajar el monto hasta lo confirmado pasa la meta a SETTLING y pide el cobro en lote")
    void loweringTheTargetStartsTheSettlement() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(1000));
        Long contributionId = held(goalId, student, 800);

        ResponseEntity<String> lowered = lowerTarget(COURSE_ID, goalId, 800);

        assertThat(lowered.getStatusCode().value()).as(lowered.getBody()).isEqualTo(200);
        assertThat(goalRepository.findById(goalId).orElseThrow().getStatus()).isEqualTo(GoalStatus.SETTLING);
        OutboxEventEntity command = goalCommandsOf(goalId, COLLECTIVE_CONFIRM).getFirst();
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);
        assertThat(command.getMessageKey()).isEqualTo(collectiveKeyOf(goalId));
        assertThat(command.getPayload())
                .contains("\"expected_hold_ids\":[\"" + contribution(contributionId).getHoldId() + "\"]")
                .contains("\"expected_total_amount\":800");
    }

    private Long held(Long goalId, String student, long amount) {
        ResponseEntity<String> accepted = contribute(COURSE_ID, goalId, student, amount, UUID.randomUUID().toString());
        assertThat(accepted.getStatusCode().value()).as(accepted.getBody()).isEqualTo(202);
        Long contributionId = json(accepted).path("contribution_id").asLong();
        awaitStatus(contributionId, GoalContributionStatus.HELD);
        return contributionId;
    }

    private void awaitSettling(Long goalId) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(goalRepository.findById(goalId).orElseThrow()
                .getStatus()).isEqualTo(GoalStatus.SETTLING));
    }
}
