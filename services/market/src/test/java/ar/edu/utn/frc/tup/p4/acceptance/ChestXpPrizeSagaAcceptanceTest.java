package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The purchase saga of a chest that gives XP (DEC-033) over HTTP, with the
 * mock transport answering as Banco and Accounting: the XP is asked for with
 * {@code CHEST_XP_CREDIT} only after the charge, and never when the hold is
 * rejected.
 */
@TestPropertySource(properties = "market.chests.xp-prizes.enabled=true")
@DisplayName("DEC-033: saga de compra de un cofre de XP de punta a punta")
class ChestXpPrizeSagaAcceptanceTest extends ChestSagaAcceptanceSupport {

    private static final String XP_PRIZE = "{\"reward_kind\": \"XP\", \"xp_amount\": 1500, \"rarity\": \"EPIC\"}";

    @Test
    @DisplayName("el XP se pide con CHEST_XP_CREDIT después de HOLD_CONFIRMED; la orden queda CONFIRMED")
    void xp_should_beAskedForAfterTheCharge() {
        String course = uuidCourse();
        long chestId = publishedChest(course, XP_PRIZE);

        long orderId = buy(course, chestId, "k-saga-xp", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getItemType()).isNull();
        assertThat(order.getQuantity()).isEqualTo(1);
        OutboxEventEntity credit = single(orderId, "CHEST_XP_CREDIT");
        JsonNode payload = payload(credit);
        assertThat(payload.path("amount").asInt()).isEqualTo(1500);
        assertThat(payload.path("order_id").asText()).isEqualTo(order.bankOrderId());
        assertThat(payload.path("course_id").asText()).isEqualTo(course);
        assertThat(payload.path("student_id").asText()).isEqualTo(order.getStudentId());
        assertThat(single(orderId, "HOLD_CONFIRM_REQUESTED").getCreatedAt()).isBeforeOrEqualTo(credit.getCreatedAt());
        assertThat(events(orderId, "CHEST_REWARD_CREDIT")).isEmpty();
        assertThat(events(orderId, "ITEM_CONFIRMED")).isEmpty();
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).isEmpty();
        JsonNode notice = payload(single(orderId, "PURCHASE_CONFIRMED"));
        assertThat(notice.path("item_type").isNull()).isTrue();
        assertThat(notice.path("quantity").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("el detalle de la orden muestra el premio de XP sorteado")
    void orderDetail_should_showTheDrawnXp() {
        String course = uuidCourse();
        long chestId = publishedChest(course, XP_PRIZE);
        long orderId = buy(course, chestId, "k-saga-xp-read", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        JsonNode prize = body(send(HttpMethod.GET, "/api/market/orders/" + orderId, null, as("STUDENT", STUDENT)))
                .path("drawn_prize");

        assertThat(prize.path("reward_kind").asText()).isEqualTo("XP");
        assertThat(prize.path("xp_amount").asInt()).isEqualTo(1500);
        assertThat(prize.path("reward_name").asText()).isEqualTo("1.500 XP");
        assertThat(prize.path("rarity").asText()).isEqualTo("EPIC");
        assertThat(prize.has("coin_amount")).isFalse();
        assertThat(prize.has("item_value")).isFalse();
        assertThat(prize.has("item_type")).isFalse();
    }

    @Test
    @DisplayName("Banco rechaza el hold: no se pide el XP")
    void rejectedHold_should_askForNoXp() {
        String course = uuidCourse();
        long chestId = publishedChest(course, XP_PRIZE);
        String student = MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID;

        long orderId = buy(course, chestId, "k-saga-xp-reject", student);
        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(events(orderId, "CHEST_XP_CREDIT")).isEmpty();
        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(events(orderId, "ITEM_REVOKE_REQUESTED")).isEmpty();
    }

    @Test
    @DisplayName("una cohorte sin UUID no puede vender un cofre con XP: 400 en el curso, antes del sorteo y sin orden")
    void nonUuidCourse_should_beRejectedBeforeTheDraw() {
        String course = course("xp-not-uuid");
        long chestId = publishedChest(course, XP_PRIZE);

        ResponseEntity<String> response = purchase(course, chestId, "k-saga-xp-course-not-uuid", STUDENT);

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(400);
        JsonNode body = read(response);
        assertThat(body.path("errors").findValuesAsText("field")).containsExactly("courseId");
        assertThat(body.path("errors").findValuesAsText("code")).containsExactly("VALIDATION_INVALID_FORMAT");
        assertThat(orderRepository.findAll()).noneMatch(order -> course.equals(order.getCourseId()));
    }
}
