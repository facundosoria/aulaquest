package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankDeactivationSimulator;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * US-9474 T02: the mock bank's answer to the collective charge, end to end.
 * With every hold still pending the charge is confirmed and the goal is
 * funded; when a contributor's account was deactivated the charge is
 * rejected with {@code HOLD_SET_MISMATCH}, nobody pays and the goal reopens
 * without retrying. The leaving contribution is {@code RELEASED} by the
 * US-9475 hold release handler.
 */
@DisplayName("US-9474 T02: respuesta al cobro en lote de la meta, de punta a punta")
class GoalSettlementRepliesAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_9474_T02";

    private static final String COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";

    @Autowired
    private MockBankDeactivationSimulator deactivationSimulator;

    @BeforeEach
    void letTheBankAnswer() {
        answerCollectiveCharges();
    }

    @Test
    @DisplayName("Con todos los holds vigentes, el cobro se confirma: la meta queda FUNDED y los aportes CHARGED")
    void confirmedChargeFundsTheGoal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String first = funded(newStudent());
        String last = funded(newStudent());

        Long firstId = held(goalId, first, 800);
        Long lastId = accepted(goalId, last, 400);

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(goalId)).isEqualTo(GoalStatus.FUNDED));
        assertThat(contribution(firstId).getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
        assertThat(contribution(lastId).getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);
        assertThat(mockBankBalances.amountOf(contribution(firstId).getHoldId())).isEmpty();
    }

    @Test
    @DisplayName("Si un aportante se dio de baja, el cobro se rechaza con HOLD_SET_MISMATCH: nadie paga y la meta "
            + "vuelve a OPEN sin reintentar")
    void holdSetMismatchReopensTheGoalWithoutRetrying() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String leaving = funded(newStudent());
        String last = funded(newStudent());
        Long leavingId = held(goalId, leaving, 800);
        CountDownLatch answer = holdBackCollectiveAnswers();

        Long lastId = held(goalId, last, 400);

        await().atMost(WAIT).until(() -> statusOf(goalId) == GoalStatus.SETTLING);
        assertThat(deactivationSimulator.deactivateAccount(leaving, COURSE_ID)).hasSize(1);
        awaitStatus(leavingId, GoalContributionStatus.RELEASED);
        answer.countDown();

        await().atMost(WAIT).until(() -> goalCommandsOf(goalId, COLLECTIVE_CONFIRM).size() == 1);
        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(goalId)).isEqualTo(GoalStatus.OPEN));
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);
        assertThat(contribution(lastId).getStatus()).isEqualTo(GoalContributionStatus.HELD);
        assertThat(contribution(leavingId).getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
        assertThat(mockBankBalances.amountOf(contribution(lastId).getHoldId()))
                .hasValueSatisfying(held -> assertThat(held).isEqualByComparingTo("400"));
    }

    private String funded(String student) {
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(1000));
        return student;
    }

    private Long held(Long goalId, String student, long amount) {
        Long contributionId = accepted(goalId, student, amount);
        awaitStatus(contributionId, GoalContributionStatus.HELD);
        return contributionId;
    }

    private Long accepted(Long goalId, String student, long amount) {
        ResponseEntity<String> accepted = contribute(COURSE_ID, goalId, student, amount, UUID.randomUUID().toString());
        assertThat(accepted.getStatusCode().value()).as(accepted.getBody()).isEqualTo(202);
        return json(accepted).path("contribution_id").asLong();
    }

    private GoalStatus statusOf(Long goalId) {
        return goalRepository.findById(goalId).map(GoalEntity::getStatus).orElseThrow();
    }
}
