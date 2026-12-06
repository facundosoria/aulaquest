package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end chest purchase saga tests with synchronous order holds transport
 * ({@code market.holds.orders.transport=mock}).
 * Covers each prize kind (equipment, life, coins, XP) and rejection due to insufficient funds,
 * verifying that no {@code HOLD_CREATE_REQUESTED} or {@code HOLD_CONFIRM_REQUESTED}
 * events are written to the outbox.
 */
@TestPropertySource(properties = {
        "market.holds.orders.transport=mock",
        "market.chests.coin-prizes.enabled=true",
        "market.chests.xp-prizes.enabled=true"
})
@DisplayName("chest purchase saga: synchronous transport with mock")
class ChestPurchaseSyncSagaAcceptanceTest extends ChestSagaAcceptanceSupport {

    private static final String COINS_PRIZE = "{\"reward_kind\": \"COINS\", \"coin_amount\": 150, \"rarity\": \"EPIC\"}";

    private static final String XP_PRIZE = "{\"reward_kind\": \"XP\", \"xp_amount\": 300, \"rarity\": \"RARE\"}";

    @Test
    @DisplayName("Equipment prize: delivered and confirmed without hold outbox events")
    void equipment_should_beDeliveredThenConfirmed_withoutHoldOutboxCommands() {
        String course = course("sync-item");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));

        long orderId = buy(course, chestId, "k-sync-item", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        ChestOrderDrawEntity draw = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow();
        JsonNode item = payload(single(orderId, "ITEM_CONFIRMED"));
        assertThat(item.path("catalog_item_id").asText()).isEqualTo(draw.getItemSnapshot().getTemplateId());
        assertThat(item.path("item_type").asText()).isEqualTo("SHIELD");

        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("Life prize: delivered after confirmation without hold outbox events")
    void life_should_beDeliveredAfterTheCharge_withoutHoldOutboxCommands() {
        String course = course("sync-life");
        Long lifeOffer = saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.LIFE).customName("Dos vidas")
                .coinPrice(30).livesGranted(2).active(true).deleted(false).build());
        long chestId = publishedChest(course, rarePrize(lifeOffer, "COMMON"));

        long orderId = buy(course, chestId, "k-sync-life", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OutboxEventEntity life = single(orderId, "LIFE_PURCHASE_CONFIRMED");
        assertThat(payload(life).path("quantity").asInt()).isEqualTo(2);

        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("Coins prize: CHEST_REWARD_CREDIT requested after confirmation without hold outbox events")
    void coins_should_beAskedForAfterTheCharge_withoutHoldOutboxCommands() {
        String course = course("sync-coins");
        long chestId = publishedChest(course, COINS_PRIZE);

        long orderId = buy(course, chestId, "k-sync-coins", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        OutboxEventEntity credit = single(orderId, "CHEST_REWARD_CREDIT");
        JsonNode payload = payload(credit);
        assertThat(payload.path("amount").asInt()).isEqualTo(150);
        assertThat(payload.path("order_id").asText()).isEqualTo(order.bankOrderId());

        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("XP prize: CHEST_XP_CREDIT requested after confirmation without hold outbox events")
    void xp_should_beAskedForAfterTheCharge_withoutHoldOutboxCommands() {
        String course = uuidCourse();
        long chestId = publishedChest(course, XP_PRIZE);

        long orderId = buy(course, chestId, "k-sync-xp", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        JsonNode payload = payload(single(orderId, "CHEST_XP_CREDIT"));
        assertThat(payload.path("amount").asInt()).isEqualTo(300);
        assertThat(payload.path("order_id").asText()).isEqualTo(order.bankOrderId());
        assertThat(payload.path("course_id").asText()).isEqualTo(course);

        assertThat(events(orderId, "CHEST_REWARD_CREDIT")).isEmpty();
        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("Insufficient funds on an XP chest: rejected without asking for the XP")
    void insufficientFunds_should_askForNoXp() {
        String course = uuidCourse();
        long chestId = publishedChest(course, XP_PRIZE);

        long orderId = buy(course, chestId, "k-sync-xp-reject", MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID);
        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(events(orderId, "CHEST_XP_CREDIT")).isEmpty();
        assertThat(events(orderId, "ITEM_REVOKE_REQUESTED")).isEmpty();
    }

    @Test
    @DisplayName("Insufficient funds: rejected without hold outbox events and without reward credit")
    void insufficientFunds_should_rejectWithoutHoldCommands() {
        String course = course("sync-rej");
        long chestId = publishedChest(course, COINS_PRIZE);
        String student = MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID;

        long orderId = buy(course, chestId, "k-sync-reject", student);
        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(events(orderId, "CHEST_REWARD_CREDIT")).isEmpty();
        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
    }
}
