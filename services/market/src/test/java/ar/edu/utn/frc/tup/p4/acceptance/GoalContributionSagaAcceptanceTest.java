package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * US-9473 T06: the hold saga of a contribution, end to end with the mock
 * bank's balances. A rejected first hold gives its amount back to the other
 * students and the student may retry (CA5, BDD 3), a rejected increase keeps
 * the previous total (CA5), a hold created after the goal failed is released
 * with {@code COLLECTIVE_LATE_CONTRIBUTION} and its coins come back (CA6),
 * and a direct purchase of the same student runs its own saga beside a
 * contribution. The mock's answer is held back where something has to
 * happen between the command and the answer.
 */
@DisplayName("US-9473 T06: saga del aporte con el banco mock, de punta a punta")
class GoalContributionSagaAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_T06_SAGA";

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private final List<Long> offerIds = new ArrayList<>();

    @AfterEach
    void cleanUpPurchases() {
        List<OrderEntity> orders = orderRepository.findAll().stream()
                .filter(order -> offerIds.contains(order.getOfferId()))
                .toList();
        List<Long> orderIds = orders.stream().map(OrderEntity::getId).toList();
        outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_ORDER.equals(row.getAggregateType())
                        && orderIds.contains(row.getAggregateId()))
                .toList());
        orderRepository.deleteAll(orders);
        offerRepository.deleteAllById(offerIds);
    }

    @Test
    @DisplayName("CA5 / BDD 3: un rechazo de saldo devuelve el monto a los demás y el alumno reintenta")
    void rejectedHoldGivesTheAmountBackAndTheStudentRetries() {
        Long goalId = freeGoal(COURSE_ID, 1200, 800, null);
        String studentA = newStudent();
        String studentB = newStudent();
        mockBankBalances.setBalance(studentA, COURSE_ID, BigDecimal.ZERO);
        CountDownLatch gate = holdBackBankAnswers();

        ResponseEntity<String> first = contribute(COURSE_ID, goalId, studentA, 400, UUID.randomUUID().toString());
        Long contributionA = json(first).path("contribution_id").asLong();
        ResponseEntity<String> funded = contribute(COURSE_ID, goalId, studentB, 200, UUID.randomUUID().toString());

        assertThat(amount(first, "effective_amount")).isEqualByComparingTo("400");
        assertError(funded, 409, "goal-already-funded");
        gate.countDown();
        awaitStatus(contributionA, GoalContributionStatus.REJECTED);
        assertGoal(goalId, 800, 800, SEEDED_CONTRIBUTORS);

        ResponseEntity<String> freed = contribute(COURSE_ID, goalId, studentB, 200, UUID.randomUUID().toString());
        assertThat(freed.getStatusCode().value()).as(freed.getBody()).isEqualTo(202);
        awaitStatus(json(freed).path("contribution_id").asLong(), GoalContributionStatus.HELD);

        mockBankBalances.setBalance(studentA, COURSE_ID, BigDecimal.valueOf(500));
        ResponseEntity<String> retry = contribute(COURSE_ID, goalId, studentA, 200, UUID.randomUUID().toString());
        assertThat(retry.getStatusCode().value()).as(retry.getBody()).isEqualTo(202);
        assertThat(json(retry).path("contribution_id").asLong()).isEqualTo(contributionA);
        awaitStatus(contributionA, GoalContributionStatus.HELD);
        awaitGoal(goalId, 1200, 1200, SEEDED_CONTRIBUTORS + 2);
        assertThat(mockBankBalances.balanceOf(studentA, COURSE_ID)).hasValueSatisfying(balance ->
                assertThat(balance).isEqualByComparingTo("300"));
    }

    @Test
    @DisplayName("CA5 / DEC-029: un aumento rechazado conserva el total anterior y después se puede aumentar; "
            + "el hold y los aumentos van con la key course_id:order_id de la meta")
    void rejectedIncreaseKeepsThePreviousTotal() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(300));
        Long contributionId = json(contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString()))
                .path("contribution_id").asLong();
        awaitStatus(contributionId, GoalContributionStatus.HELD);

        ResponseEntity<String> increase = contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString());

        assertThat(increase.getStatusCode().value()).as(increase.getBody()).isEqualTo(202);
        assertThat(json(increase).path("status").asString()).isEqualTo("INCREASE_REQUESTED");
        await().atMost(WAIT).untilAsserted(() -> assertThat(commandsOf(contributionId, "HOLD_INCREASE_REQUESTED"))
                .singleElement().satisfies(command -> assertThat(command.isProcessed()).isTrue()));
        await().atMost(WAIT).untilAsserted(() -> assertHeld(contributionId, "200"));
        assertGoal(goalId, 200, 200, 1);
        JsonNode mine = json(studentView(goalId, student)).path("my_contribution");
        assertThat(mine.path("confirmed_amount").decimalValue()).isEqualByComparingTo("200");
        assertThat(mine.path("last_rejected_increase").path("amount").decimalValue()).isEqualByComparingTo("200");
        assertThat(mine.path("last_rejected_increase").path("reason").asString()).isNotBlank();
        assertThat(mine.path("last_rejected_increase").path("rejected_at").asString()).isNotBlank();

        mockBankBalances.credit(student, COURSE_ID, BigDecimal.valueOf(100));
        contribute(COURSE_ID, goalId, student, 100, UUID.randomUUID().toString());

        await().atMost(WAIT).untilAsserted(() -> assertHeld(contributionId, "300"));
        assertGoal(goalId, 300, 300, 1);
        JsonNode cleared = json(studentView(goalId, student)).path("my_contribution").path("last_rejected_increase");
        assertThat(cleared.isNull()).as("a new increase clears the rejection, serialized as null").isTrue();
        assertThat(mockBankBalances.balanceOf(student, COURSE_ID)).hasValueSatisfying(balance ->
                assertThat(balance).isEqualByComparingTo("100"));
        String key = collectiveKeyOf(goalId);
        assertThat(commandsOf(contributionId, "HOLD_CREATE_REQUESTED")).singleElement()
                .satisfies(command -> assertThat(command.getMessageKey()).isEqualTo(key));
        assertThat(commandsOf(contributionId, "HOLD_INCREASE_REQUESTED")).hasSize(2)
                .allSatisfy(command -> assertThat(command.getMessageKey()).isEqualTo(key));
    }

    @Test
    @DisplayName("CA6: un hold que llega con la meta cerrada se libera, nunca se cobra y las monedas vuelven")
    void lateHoldIsReleasedAndNeverCharged() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(500));
        CountDownLatch gate = holdBackBankAnswers();

        ResponseEntity<String> accepted = contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString());
        Long contributionId = json(accepted).path("contribution_id").asLong();
        verify(goalHoldEventHandler, timeout(WAIT.toMillis())).applyHoldResult(eq(contributionId), any());
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.fail();
        goalRepository.save(goal);
        gate.countDown();

        awaitStatus(contributionId, GoalContributionStatus.RELEASED);
        GoalContributionEntity released = contribution(contributionId);
        assertThat(released.getHoldId()).isNotBlank();
        assertGoal(goalId, 0, 0, 0);
        String key = collectiveKeyOf(goalId);
        assertThat(commandsOf(contributionId, "HOLD_RELEASE_REQUESTED")).singleElement().satisfies(command -> {
            assertThat(command.getMessageKey()).isEqualTo(key);
            assertThat(command.getPayload())
                    .contains("\"hold_id\":\"" + released.getHoldId() + "\"")
                    .contains("\"release_reason\":\"COLLECTIVE_LATE_CONTRIBUTION\"");
        });
        assertThat(commandsOf(contributionId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        await().atMost(WAIT).untilAsserted(() -> assertThat(mockBankBalances.balanceOf(student, COURSE_ID))
                .hasValueSatisfying(balance -> assertThat(balance).isEqualByComparingTo("500")));
    }

    @Test
    @DisplayName("Regresión: una compra directa y un aporte del mismo alumno a la vez completan cada uno su saga")
    void directPurchaseAndContributionRunTheirOwnSagas() throws Exception {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long offerId = offer();
        String student = newStudent();
        mockBankBalances.setBalance(student, COURSE_ID, BigDecimal.valueOf(500));

        List<ResponseEntity<String>> responses = race(2, i -> i == 0
                ? purchase(COURSE_ID, offerId, student)
                : contribute(COURSE_ID, goalId, student, 200, UUID.randomUUID().toString()));

        assertThat(responses).allSatisfy(response -> assertThat(response.getStatusCode().value())
                .as(response.getBody()).isEqualTo(202));
        Long contributionId = json(responses.get(1)).path("contribution_id").asLong();
        await().atMost(WAIT).untilAsserted(() -> assertThat(orderOf(offerId).getStatus())
                .isEqualTo(OrderStatus.CONFIRMED));
        awaitStatus(contributionId, GoalContributionStatus.HELD);
        Long orderId = orderOf(offerId).getId();
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(orderId, "HOLD_CREATE_REQUESTED").stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_ORDER.equals(row.getAggregateType())))
                .singleElement().satisfies(row -> assertThat(row.getPayload()).contains("DIRECT_PURCHASE"));
        assertThat(commandsOf(contributionId, "HOLD_CREATE_REQUESTED")).singleElement().satisfies(row ->
                assertThat(row.getPayload()).contains("COLLECTIVE_PURCHASE"));
        assertGoal(goalId, 200, 200, 1);
        await().atMost(WAIT).untilAsserted(() -> assertThat(mockBankBalances.balanceOf(student, COURSE_ID))
                .hasValueSatisfying(balance -> assertThat(balance).isEqualByComparingTo("150")));
    }

    private ResponseEntity<String> studentView(Long goalId, String student) {
        return client.get()
                .uri("/api/market/courses/{courseId}/goals/{goalId}", COURSE_ID, goalId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, student)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    private void assertHeld(Long contributionId, String total) {
        GoalContributionEntity row = contribution(contributionId);
        assertThat(row.getStatus()).isEqualTo(GoalContributionStatus.HELD);
        assertThat(row.getConfirmedAmount()).isEqualByComparingTo(total);
        assertThat(row.getPendingAmount()).isEqualByComparingTo("0");
    }

    private OrderEntity orderOf(Long offerId) {
        return orderRepository.findAll().stream()
                .filter(order -> offerId.equals(order.getOfferId()))
                .reduce((a, b) -> {
                    throw new AssertionError("more than one order for the offer");
                })
                .orElseThrow();
    }

    private Long offer() {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_GOAL_T06_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo de la regresion T06")
                .coinPrice(150)
                .active(true)
                .deleted(false)
                .totalStock(5)
                .availableStock(5)
                .build()).getId();
        offerIds.add(offerId);
        return offerId;
    }
}
