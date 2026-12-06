package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankDeactivationSimulator;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.services.GoalItemDeliveryTimeoutService;
import ar.edu.utn.frc.tup.p4.services.impl.GoalItemDeliveryMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.GoalItemDeliveryTimeoutServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * US-9474 T06: a goal's settlement end to end with the mock bank. Three
 * contributors fund a shield goal and each one gets the item; a rejected
 * charge after closing fails the goal, releasing the holds with REFUND or
 * charging them as a forfeit with FORFEIT (US-9475); an external benefit is funded without
 * any item; and an item Accounting never credits fails once its deadline
 * passes. The other cases of Task #9540 are already covered by the T01–T03
 * end-to-end tests (see the change's verify report).
 */
@DisplayName("US-9474 T06: liquidación de la meta de punta a punta con el banco mock")
class GoalSettlementEndToEndAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_9474_T06";

    private static final String COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";

    private static final String ITEM_CONFIRMED = "ITEM_CONFIRMED";

    @Autowired
    private MockBankDeactivationSimulator deactivationSimulator;

    @Autowired
    private GoalProperties goalProperties;

    @Autowired
    private GoalItemDeliveryMetrics goalItemDeliveryMetrics;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("Meta con escudo y 3 aportantes: el último HOLD_CREATED pide el cobro con los 3 hold_id y el "
            + "total, la meta queda FUNDED con 3 CHARGED y cada uno recibe su ITEM_CONFIRMED y su ITEM_CREDITED")
    void threeContributorsFundTheGoalAndGetTheirItem() {
        answerCollectiveCharges();
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long firstId = held(goalId, funded(newStudent()), 400);
        Long secondId = held(goalId, funded(newStudent()), 400);
        Long lastId = accepted(goalId, funded(newStudent()), 400);
        List<Long> contributionIds = List.of(firstId, secondId, lastId);

        awaitGoalStatus(goalId, GoalStatus.FUNDED);

        assertGoal(goalId, 1200, 1200, 3);
        String holdIds = contributionIds.stream().map(id -> contribution(id).getHoldId()).sorted()
                .reduce((left, right) -> left + "\",\"" + right).orElseThrow();
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).singleElement()
                .satisfies(command -> assertThat(command.getPayload())
                        .contains("\"expected_hold_ids\":[\"" + holdIds + "\"]")
                        .contains("\"expected_total_amount\":1200"));
        String goalRef = goalRefOf(goalId);
        for (Long contributionId : contributionIds) {
            assertThat(contribution(contributionId).getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            assertThat(commandsOf(contributionId, ITEM_CONFIRMED)).singleElement()
                    .satisfies(item -> assertThat(item.getPayload()).contains("\"order_id\":\"" + goalRef + "\""));
            await().atMost(WAIT).untilAsserted(() -> assertThat(contribution(contributionId).getItemStatus())
                    .isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED));
        }
        verify(goalNotificationPublisher).goalFunded(argThat(goal -> goalId.equals(goal.getId())));
    }

    @Test
    @DisplayName("Si el cobro se rechaza por una baja con el cierre ya vencido, la meta queda FAILED, devuelve los "
            + "holds sin reintentar y no entrega ítems")
    void rejectedChargeAfterClosingFailsTheGoal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long[] contributions = rejectAfterClosing(goalId, GoalFailurePolicy.REFUND);

        awaitGoalStatus(goalId, GoalStatus.FAILED);
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);
        assertThat(commandsOf(contributions[1], "HOLD_RELEASE_REQUESTED")).hasSize(1);
        for (Long contributionId : contributions) {
            awaitStatus(contributionId, GoalContributionStatus.RELEASED);
            assertThat(commandsOf(contributionId, ITEM_CONFIRMED)).isEmpty();
        }
        verify(goalNotificationPublisher, never()).goalFunded(any());
    }

    @Test
    @DisplayName("Con pérdida, el rechazo tardío pasa la meta de SETTLING a FORFEITING, cobra por pérdida los holds "
            + "que quedan y la meta termina FAILED (US-9475)")
    void rejectedChargeAfterClosingForfeitsTheGoal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long[] contributions = rejectAfterClosing(goalId, GoalFailurePolicy.FORFEIT);

        awaitGoalStatus(goalId, GoalStatus.FAILED);
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(2)
                .anySatisfy(row -> assertThat(row.getPayload()).contains("\"settlement\":\"GOAL_FORFEITED\""));
        assertThat(contribution(contributions[0]).getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
        assertThat(contribution(contributions[1]).getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
        assertThat(commandsOf(contributions[1], ITEM_CONFIRMED)).isEmpty();
        verify(goalNotificationPublisher, never()).goalFunded(any());
    }

    @Test
    @DisplayName("Con beneficio externo la meta queda FUNDED y avisada, sin ningún ITEM_CONFIRMED")
    void externalBenefitIsFundedWithoutItems() {
        answerCollectiveCharges();
        Long goalId = externalGoal(COURSE_ID, 1000);
        Long firstId = held(goalId, funded(newStudent()), 600);
        Long lastId = accepted(goalId, funded(newStudent()), 400);

        awaitGoalStatus(goalId, GoalStatus.FUNDED);

        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);
        for (Long contributionId : List.of(firstId, lastId)) {
            GoalContributionEntity charged = contribution(contributionId);
            assertThat(charged.getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            assertThat(charged.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.NOT_APPLICABLE);
            assertThat(charged.getItemRequestedAt()).isNull();
            assertThat(commandsOf(contributionId, ITEM_CONFIRMED)).isEmpty();
        }
        verify(goalNotificationPublisher).goalFunded(argThat(goal -> goalId.equals(goal.getId())));
    }

    @Test
    @DisplayName("Un ítem que Accounting nunca acredita queda ITEM_FAILED al vencer el plazo; el acreditado no cambia")
    void uncreditedItemFailsAfterItsDeadline() {
        answerCollectiveCharges();
        Long goalId = freeGoal(COURSE_ID, 1000, 0, null);
        Long lateId = held(goalId, funded(MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID), 600);
        Long creditedId = accepted(goalId, funded(newStudent()), 400);
        awaitGoalStatus(goalId, GoalStatus.FUNDED);
        await().atMost(WAIT).untilAsserted(() -> assertThat(contribution(creditedId).getItemStatus())
                .isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED));
        assertThat(contribution(lateId).getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);

        sweepAfterTheDeadline().failOverdueDeliveries();

        assertThat(contribution(lateId).getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        assertThat(contribution(creditedId).getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
    }

    /**
     * The real deadline sweep with a clock one minute past the item credit
     * timeout, so no test waits for it and the shared clock stays as is.
     *
     * @return the sweep
     */
    private GoalItemDeliveryTimeoutService sweepAfterTheDeadline() {
        Clock later = Clock.offset(Clock.systemDefaultZone(), goalProperties.getItemCreditTimeout().plusMinutes(1));
        return new GoalItemDeliveryTimeoutServiceImpl(goalContributionRepository, goalProperties,
                goalItemDeliveryMetrics, transactionTemplate, later);
    }

    /**
     * Funds a goal whose first contributor's account is deactivated, so the
     * charge is rejected with HOLD_SET_MISMATCH once {@code closes_at} has
     * passed, with the given failure policy.
     *
     * @param goalId the goal
     * @param onFailure the goal's failure policy
     * @return the leaving and the last contribution ids
     */
    private Long[] rejectAfterClosing(Long goalId, GoalFailurePolicy onFailure) {
        String leaving = funded(newStudent());
        Long leavingId = held(goalId, leaving, 800);
        CountDownLatch answer = holdBackCollectiveAnswers();
        Long lastId = held(goalId, funded(newStudent()), 400);
        awaitGoalStatus(goalId, GoalStatus.SETTLING);

        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.setClosesAt(LocalDateTime.now().minusMinutes(1));
        goal.setOnFailure(onFailure);
        goalRepository.save(goal);

        assertThat(deactivationSimulator.deactivateAccount(leaving, COURSE_ID)).hasSize(1);
        awaitStatus(leavingId, GoalContributionStatus.RELEASED);
        assertThat(goalCommandsOf(goalId, COLLECTIVE_CONFIRM)).hasSize(1);

        answer.countDown();
        return new Long[] {leavingId, lastId};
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

    private void awaitGoalStatus(Long goalId, GoalStatus status) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(goalRepository.findById(goalId)
                .map(GoalEntity::getStatus).orElseThrow()).isEqualTo(status));
    }

    private String goalRefOf(Long goalId) {
        return goalRepository.findById(goalId).map(GoalEntity::bankOrderId).orElseThrow();
    }
}
