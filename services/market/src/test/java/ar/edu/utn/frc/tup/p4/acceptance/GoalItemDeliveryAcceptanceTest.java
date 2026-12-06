package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * US-9474 T03: a funded goal delivers its item, end to end. Every charged
 * contributor gets one {@code ITEM_CONFIRMED} on {@code market.events},
 * keyed by its student, and none is written before the collective charge is
 * confirmed (CA2) or again on a redelivered confirmation.
 */
@DisplayName("US-9474 T03: entrega del ítem de la meta cumplida, de punta a punta")
class GoalItemDeliveryAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_9474_T03";

    private static final String COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";

    private static final String ITEM_CONFIRMED = "ITEM_CONFIRMED";

    @Autowired
    private MessagingProperties messagingProperties;

    @Test
    @DisplayName("Con el cobro confirmado, cada aportante recibe un ITEM_CONFIRMED con key student_id, "
            + "order_id = catalog_item_id = goal_ref, escrito después del cobro, y el ITEM_CREDITED lo cierra")
    void fundedGoalDeliversOneItemPerContributor() {
        answerCollectiveCharges();
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String first = funded(newStudent());
        String last = funded(newStudent());
        Long firstId = held(goalId, first, 800);
        Long lastId = accepted(goalId, last, 400);

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(goalId)).isEqualTo(GoalStatus.FUNDED));

        String goalRef = goalRefOf(goalId);
        OutboxEventEntity charge = goalCommandsOf(goalId, COLLECTIVE_CONFIRM).getFirst();
        for (Long contributionId : List.of(firstId, lastId)) {
            List<OutboxEventEntity> items = commandsOf(contributionId, ITEM_CONFIRMED);
            assertThat(items).hasSize(1);
            OutboxEventEntity item = items.getFirst();
            assertThat(item.getTopic()).isEqualTo(messagingProperties.getTopics().getMarketEvents());
            assertThat(item.getMessageKey()).isEqualTo(contribution(contributionId).getStudentId());
            assertThat(item.getPayload())
                    .contains("\"order_id\":\"" + goalRef + "\"")
                    .contains("\"catalog_item_id\":\"" + goalRef + "\"")
                    .contains("\"item_name\":\"" + SEEDED_ITEM_NAME + "\"")
                    .contains("\"max_charges\":2");
            assertThat(item.getCreatedAt()).isAfterOrEqualTo(charge.getCreatedAt());
            assertThat(contribution(contributionId).getStatus()).isEqualTo(GoalContributionStatus.CHARGED);
            assertThat(contribution(contributionId).getItemRequestedAt()).isNotNull();
            await().atMost(WAIT).untilAsserted(() -> assertThat(contribution(contributionId).getItemStatus())
                    .isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED));
        }
    }

    @Test
    @DisplayName("Mientras el cobro no se confirma no hay ITEM_CONFIRMED; una confirmación repetida no los duplica")
    void noItemBeforeTheChargeNorTwice() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long firstId = held(goalId, funded(newStudent()), 800);
        Long lastId = held(goalId, funded(newStudent()), 400);
        await().atMost(WAIT).until(() -> goalCommandsOf(goalId, COLLECTIVE_CONFIRM).size() == 1);
        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.SETTLING);
        assertThat(itemsOf(firstId, lastId)).isEmpty();

        EventEnvelope<CollectivePurchaseEventDto> confirmed = confirmationOf(goalId);
        deliverCollectiveAnswer(confirmed);

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.FUNDED);
        assertThat(itemsOf(firstId, lastId)).hasSize(2);

        deliverCollectiveAnswer(confirmed);
        deliverCollectiveAnswer(confirmationOf(goalId));

        assertThat(itemsOf(firstId, lastId)).hasSize(2);
    }

    private EventEnvelope<CollectivePurchaseEventDto> confirmationOf(Long goalId) {
        return EventEnvelope.of(AccountingCollectivePurchaseEventHandler.EVENT_TYPE_CONFIRMED, "accounting-service",
                new CollectivePurchaseEventDto(null, goalRefOf(goalId), COURSE_ID, null, null, null, null))
                .withOrganization(TestOrganizations.ORG_A);
    }

    private List<OutboxEventEntity> itemsOf(Long... contributionIds) {
        return List.of(contributionIds).stream()
                .flatMap(contributionId -> commandsOf(contributionId, ITEM_CONFIRMED).stream())
                .toList();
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

    private String goalRefOf(Long goalId) {
        return goalRepository.findById(goalId).map(GoalEntity::bankOrderId).orElseThrow();
    }

    private GoalStatus statusOf(Long goalId) {
        return goalRepository.findById(goalId).map(GoalEntity::getStatus).orElseThrow();
    }
}
