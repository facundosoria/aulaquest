package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chest purchase saga over HTTP (US-12004 T04 / Task #12019): the mock transport answers as
 * Banco and Accounting through the same handlers a real broker reaches, so each scenario runs the
 * whole saga in process. BDD 1 and CA4 for equipment (DEC-025), CA5 for a life (DEC-007), a hold
 * rejected by Banco and a duplicate {@code HOLD_CREATED}.
 */
@DisplayName("US-12004 T04: saga de compra de cofres de punta a punta")
class ChestPurchaseSagaAcceptanceTest extends ChestSagaAcceptanceSupport {

    @Autowired
    private OrderItemProvisionService provisionService;

    @Autowired
    private ar.edu.utn.frc.tup.p4.services.OrderConfirmationService confirmationService;

    @Autowired
    private ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService rollbackService;

    @Autowired
    private ar.edu.utn.frc.tup.p4.services.OrderHoldService holdService;

    @Test
    @DisplayName("BDD 1 / CA4: equipamiento entregado con la copia y después cobrado; la orden queda CONFIRMED")
    void equipment_should_beDeliveredThenCharged() {
        String course = course("saga-item");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));

        long orderId = buy(course, chestId, "k-saga-item", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        ChestOrderDrawEntity draw = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow();
        JsonNode item = payload(single(orderId, "ITEM_CONFIRMED"));
        assertThat(item.path("catalog_item_id").asText()).isEqualTo(draw.getItemSnapshot().getTemplateId());
        assertThat(item.path("item_name").asText()).isEqualTo(draw.getItemSnapshot().getItemName());
        assertThat(item.path("max_charges").asInt()).isEqualTo(3);
        assertThat(item.path("item_type").asText()).isEqualTo("SHIELD");
        assertThat(single(orderId, "ITEM_CONFIRMED").getCreatedAt())
                .isBeforeOrEqualTo(single(orderId, "HOLD_CONFIRM_REQUESTED").getCreatedAt());
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("CA4: si falla la acreditación, la orden se cancela y se libera el hold, sin cobrar")
    void failedCredit_should_cancelAndReleaseTheHold() {
        String course = course("saga-fail");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        String student = MockOrderEventPublisher.ITEM_CREDIT_FAILED_STUDENT_ID;

        long orderId = buy(course, chestId, "k-saga-fail", student);
        awaitStatus(orderId, OrderStatus.CANCELLED);

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
        assertThat(events(orderId, "HOLD_RELEASE_REQUESTED")).hasSize(1);
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_FAILED")).hasSize(1);
    }

    @Test
    @DisplayName("CA5: una vida se entrega con LIFE_PURCHASE_CONFIRMED solo después de HOLD_CONFIRMED")
    void life_should_beDeliveredAfterTheCharge() {
        String course = course("saga-life");
        Long lifeOffer = saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.LIFE).customName("Dos vidas")
                .coinPrice(30).livesGranted(2).active(true).deleted(false).build());
        long chestId = publishedChest(course, rarePrize(lifeOffer, "COMMON"));

        long orderId = buy(course, chestId, "k-saga-life", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OutboxEventEntity life = single(orderId, "LIFE_PURCHASE_CONFIRMED");
        assertThat(payload(life).path("quantity").asInt()).isEqualTo(2);
        assertThat(single(orderId, "HOLD_CONFIRM_REQUESTED").getCreatedAt()).isBeforeOrEqualTo(life.getCreatedAt());
        assertThat(events(orderId, "ITEM_CONFIRMED")).isEmpty();
    }

    @Test
    @DisplayName("Banco rechaza el hold: la orden queda rechazada, sin entrega y sin mostrar el premio")
    void rejectedHold_should_deliverNothing() {
        String course = course("saga-reject");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        String student = MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID;

        long orderId = buy(course, chestId, "k-saga-reject", student);
        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(events(orderId, "ITEM_CONFIRMED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId)).isPresent();
        ResponseEntity<String> stream = send(HttpMethod.GET, "/api/market/orders/stream/" + orderId, null,
                as("STUDENT", student));
        assertThat(stream.getBody()).doesNotContain("drawn_prize");
    }

    @Test
    @DisplayName("Un HOLD_CREATED repetido no publica un segundo ITEM_CONFIRMED ni cambia el sorteo")
    void duplicateHoldCreated_should_beIgnored() {
        String course = course("saga-dup");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = buy(course, chestId, "k-saga-dup", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        Long rewardId = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow().getRewardId();

        provisionService.requestProvision(orderId);

        assertThat(events(orderId, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow().getRewardId()).isEqualTo(rewardId);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    @DisplayName("Rollback y hold liberado con el ítem en camino: se cancela, se revoca y se libera sin leer ofertas")
    void rollbackWithTheItemOnItsWay_should_revokeAndRelease() {
        String course = course("saga-rollback");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long first = buy(course, chestId, "k-saga-rb-1", WAITING_ITEM);
        long second = buy(course, chestId, "k-saga-rb-2", WAITING_ITEM);
        awaitStatus(first, OrderStatus.ITEM_PROVISION_REQUESTED);
        awaitStatus(second, OrderStatus.ITEM_PROVISION_REQUESTED);

        rollbackService.rollback(first, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        holdService.cancelReleasedHold(second);

        assertThat(orderRepository.findById(first).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(events(first, "ITEM_REVOKE_REQUESTED")).hasSize(1);
        assertThat(events(first, "HOLD_RELEASE_REQUESTED")).hasSize(1);
        assertThat(orderRepository.findById(second).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("ITEM_CREDITED, HOLD_CONFIRMED e ITEM_CREDIT_FAILED tardíos sobre una orden CONFIRMED se ignoran")
    void lateRepliesOnAConfirmedOrder_should_beIgnored() {
        String course = course("saga-late");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = buy(course, chestId, "k-saga-late", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        long before = outboxRepository.count();

        provisionService.applyItemCredited(orderId);
        confirmationService.applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(new BigDecimal("100")));
        provisionService.applyItemCreditFailed(orderId, "LATE");

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
        assertThat(outboxRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("Una copia sin template id escrita a mano: la orden se cancela y el hold se libera")
    void undeliverableCopy_should_cancelAndRelease() {
        String course = course("saga-notpl");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        ChestRewardEntity prize = prizesOf(chestId).get(0);
        prize.setItemSnapshot(prize.getItemSnapshot().toBuilder().templateId(null).build());
        rewardRepository.saveAndFlush(prize);

        long orderId = buy(course, chestId, "k-saga-notpl", STUDENT);
        awaitStatus(orderId, OrderStatus.CANCELLED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.ITEM_PROVISION_FAILED);
        assertThat(events(orderId, "HOLD_RELEASE_REQUESTED")).hasSize(1);
        assertThat(events(orderId, "ITEM_CONFIRMED")).isEmpty();
    }
}
