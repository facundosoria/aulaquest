package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The purchase saga of a chest that gives coins (DEC-034) over HTTP, with the
 * mock transport answering as Banco and Accounting: the coins are asked for
 * with {@code CHEST_REWARD_CREDIT} only after the charge, and never when the
 * hold is rejected.
 */
@TestPropertySource(properties = "market.chests.coin-prizes.enabled=true")
@DisplayName("DEC-034: saga de compra de un cofre de monedas de punta a punta")
class ChestCoinPrizeSagaAcceptanceTest extends ChestSagaAcceptanceSupport {

    private static final String COINS_PRIZE = "{\"reward_kind\": \"COINS\", \"coin_amount\": 150, \"rarity\": \"EPIC\"}";

    @Test
    @DisplayName("las monedas se piden con CHEST_REWARD_CREDIT después de HOLD_CONFIRMED; la orden queda CONFIRMED")
    void coins_should_beAskedForAfterTheCharge() {
        String course = course("coins-ok");
        long chestId = publishedChest(course, COINS_PRIZE);

        long orderId = buy(course, chestId, "k-saga-coins", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getItemType()).isNull();
        assertThat(order.getQuantity()).isEqualTo(1);
        OutboxEventEntity credit = single(orderId, "CHEST_REWARD_CREDIT");
        JsonNode payload = payload(credit);
        assertThat(payload.path("amount").asInt()).isEqualTo(150);
        assertThat(payload.path("order_id").asText()).isEqualTo(order.bankOrderId());
        assertThat(payload.path("course_id").asText()).isEqualTo(course);
        assertThat(payload.path("student_id").asText()).isEqualTo(order.getStudentId());
        assertThat(single(orderId, "HOLD_CONFIRM_REQUESTED").getCreatedAt()).isBeforeOrEqualTo(credit.getCreatedAt());
        assertThat(events(orderId, "ITEM_CONFIRMED")).isEmpty();
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).isEmpty();
        JsonNode notice = payload(single(orderId, "PURCHASE_CONFIRMED"));
        assertThat(notice.path("item_type").isNull()).isTrue();
        assertThat(notice.path("quantity").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("el detalle de la orden muestra el premio de monedas sorteado")
    void orderDetail_should_showTheDrawnCoins() {
        String course = course("coins-read");
        long chestId = publishedChest(course, COINS_PRIZE);
        long orderId = buy(course, chestId, "k-saga-coins-read", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        JsonNode prize = body(send(HttpMethod.GET, "/api/market/orders/" + orderId, null, as("STUDENT", STUDENT)))
                .path("drawn_prize");

        assertThat(prize.path("reward_kind").asText()).isEqualTo("COINS");
        assertThat(prize.path("coin_amount").asInt()).isEqualTo(150);
        assertThat(prize.path("reward_name").asText()).isEqualTo("150 monedas");
        assertThat(prize.path("rarity").asText()).isEqualTo("EPIC");
        assertThat(prize.has("item_type")).isFalse();
    }

    @Test
    @DisplayName("Banco rechaza el hold: no se piden las monedas")
    void rejectedHold_should_askForNoCoins() {
        String course = course("coins-rej");
        long chestId = publishedChest(course, COINS_PRIZE);
        String student = MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID;

        long orderId = buy(course, chestId, "k-saga-coins-reject", student);
        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(events(orderId, "CHEST_REWARD_CREDIT")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "ITEM_REVOKE_REQUESTED")).isEmpty();
    }
}
