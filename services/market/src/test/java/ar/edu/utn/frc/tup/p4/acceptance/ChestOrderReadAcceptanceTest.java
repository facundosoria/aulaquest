package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Reading chest orders over HTTP (US-12004 T04 / Task #12019, CA6): the stream, the detail, the
 * history, the cancellation and the sales summaries work with an order that has no offer, and the
 * student sees the prize only once the order is {@code CONFIRMED}. The mock transport runs the saga
 * in process; the reserved student {@code student-accounting-item-timeout} keeps an order waiting for
 * {@code ITEM_CREDITED}. An order before its hold is saved straight in the database, because the mock
 * always answers the hold.
 */
@DisplayName("US-12004 T04: lecturas de órdenes de cofre")
class ChestOrderReadAcceptanceTest extends ChestAcceptanceSupport {

    @org.springframework.beans.factory.annotation.Autowired
    private ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository drawRepository;

    /** Student whose purchases complete. */
    private static final String STUDENT = "student-chest-reader";

    /** Student whose item is never credited. */
    private static final String WAITING_ITEM = MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID;

    @Test
    @DisplayName("SSE: el alumno ve order_kind y chest_id pero no el premio mientras corre la saga")
    void stream_should_hideThePrize_whileTheSagaRuns() {
        String course = course("sse-hidden");
        long chestId = publishedChest(course);
        long orderId = buy(course, chestId, "k-sse-hidden", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);

        JsonNode frame = frame(send(HttpMethod.GET, "/api/market/orders/stream/" + orderId, null,
                student(WAITING_ITEM)));

        assertThat(frame.path("status").asText()).isEqualTo("ITEM_PROVISION_REQUESTED");
        assertThat(frame.path("order_kind").asText()).isEqualTo("CHEST");
        assertThat(frame.path("chest_id").asLong()).isEqualTo(chestId);
        assertThat(frame.has("drawn_prize")).isFalse();
    }

    @Test
    @DisplayName("SSE y detalle: con la orden CONFIRMED el premio sale en snake_case")
    void streamAndDetail_should_showThePrize_whenConfirmed() {
        String course = course("sse-shown");
        long chestId = publishedChest(course);
        long orderId = buy(course, chestId, "k-sse-shown", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        JsonNode streamed = frame(send(HttpMethod.GET, "/api/market/orders/stream/" + orderId, null, student(STUDENT)))
                .path("drawn_prize");
        JsonNode detailed = body(send(HttpMethod.GET, "/api/market/orders/" + orderId, null, student(STUDENT)))
                .path("drawn_prize");

        for (JsonNode prize : new JsonNode[] {streamed, detailed}) {
            assertThat(prize.path("rarity").asText()).isEqualTo("EPIC");
            assertThat(prize.path("item_type").asText()).isEqualTo("SHIELD");
            assertThat(prize.path("chest_name").asText()).isEqualTo("Cofre de lectura");
            assertThat(prize.path("reward_name").asText()).startsWith("Escudo");
            assertThat(prize.path("charges").asInt()).isEqualTo(3);
            assertThat(prize.has("reward_id")).isTrue();
            assertThat(prize.has("rewardId")).isFalse();
        }
    }

    @Test
    @DisplayName("SSE: un ADMIN ve el premio en cualquier estado")
    void stream_should_showThePrize_toAnAdmin() {
        String course = course("sse-admin");
        long chestId = publishedChest(course);
        long orderId = buy(course, chestId, "k-sse-admin", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);

        JsonNode frame = frame(send(HttpMethod.GET, "/api/market/orders/stream/" + orderId, null,
                as("ADMIN", "admin-1")));

        assertThat(frame.path("status").asText()).isEqualTo("ITEM_PROVISION_REQUESTED");
        assertThat(frame.path("drawn_prize").path("rarity").asText()).isEqualTo("EPIC");
    }

    @Test
    @DisplayName("Detalle: 200 con el nombre del cofre y sin el premio mientras corre la saga")
    void detail_should_work_withoutThePrize_whileTheSagaRuns() {
        String course = course("detail");
        long chestId = publishedChest(course);
        long orderId = buy(course, chestId, "k-detail", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);

        JsonNode detail = body(send(HttpMethod.GET, "/api/market/orders/" + orderId, null, student(WAITING_ITEM)));

        assertThat(detail.path("custom_name").asText()).isEqualTo("Cofre de lectura");
        assertThat(detail.path("order_kind").asText()).isEqualTo("CHEST");
        assertThat(detail.path("chest_id").asLong()).isEqualTo(chestId);
        assertAbsent(detail, "offer_id");
        assertAbsent(detail, "drawn_prize");
    }

    @Test
    @DisplayName("Historial: 200 con una orden directa y una de cofre, cada una con su nombre")
    void history_should_listDirectAndChestOrders() {
        String course = course("history");
        long chestId = publishedChest(course);
        buy(course, chestId, "k-history-chest", STUDENT);
        Long offerId = shield(course, 40);
        ResponseEntity<String> direct = send(HttpMethod.POST, "/api/market/courses/" + course + "/orders",
                "{\"offer_id\": " + offerId + ", \"idempotency_key\": \"k-history-direct\"}", student(STUDENT));
        assertThat(direct.getStatusCode().value()).isEqualTo(202);

        JsonNode page = body(send(HttpMethod.GET, "/api/market/orders?courseId=" + course, null, student(STUDENT)));

        assertThat(page.path("content")).hasSize(2);
        assertThat(page.toString()).contains("\"custom_name\":\"Cofre de lectura\"")
                .contains("\"custom_name\":\"Escudo 40\"");
    }

    @Test
    @DisplayName("Cancelación antes del hold: 200, sin leer ninguna oferta y sin premio")
    void cancellation_should_work_beforeTheHold() {
        String course = course("cancel");
        long chestId = publishedChest(course);
        long orderId = savedOrderBeforeTheHold(course, chestId);

        JsonNode body = body(send(HttpMethod.POST, "/api/market/orders/" + orderId + "/cancel", null,
                student(STUDENT)));

        assertThat(body.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(body.path("custom_name").asText()).isEqualTo("Cofre de lectura");
        assertAbsent(body, "drawn_prize");
    }

    @Test
    @DisplayName("Cancelación con el ítem en camino: 409 y la orden no cambia")
    void cancellation_should_beRejected_whileTheItemIsCredited() {
        String course = course("cancel-item");
        long chestId = publishedChest(course);
        long orderId = buy(course, chestId, "k-cancel-item", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);

        assertProblem(send(HttpMethod.POST, "/api/market/orders/" + orderId + "/cancel", null, student(WAITING_ITEM)),
                409, "order-not-cancellable");
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
    }

    @Test
    @DisplayName("Resúmenes de ventas del curso y de la plataforma con una orden de cofre confirmada: 200")
    void salesSummaries_should_ignoreChestOrders() {
        String course = course("sales");
        long chestId = publishedChest(course);
        awaitStatus(buy(course, chestId, "k-sales", STUDENT), OrderStatus.CONFIRMED);

        ResponseEntity<String> courseSummary = send(HttpMethod.GET, "/api/market/courses/" + course + "/sales/summary",
                null, as(PROFESSOR_ROLE, PROFESSOR));
        ResponseEntity<String> platform = send(HttpMethod.GET, "/api/market/sales/summary", null,
                as("ADMIN", "admin-1"));

        assertThat(courseSummary.getStatusCode().value()).as("body %s", courseSummary.getBody()).isEqualTo(200);
        assertThat(courseSummary.getBody()).doesNotContain("\"offer_id\":null");
        assertThat(platform.getStatusCode().value()).as("body %s", platform.getBody()).isEqualTo(200);
        assertThat(platform.getBody()).doesNotContain("\"offer_id\":null");
    }

    // ------------------------------------------------------------------ helpers

    private long publishedChest(String course) {
        String body = "{\"name\": \"Cofre de lectura\", \"coin_price\": 100, \"prizes\": [{\"reward_kind\": \"ITEM\", "
                + "\"source_offer_id\": " + shield(course, 10) + ", \"rarity\": \"EPIC\"}]}";
        long chestId = id(body(created(course, body)));
        ResponseEntity<String> published = send(HttpMethod.POST, chest(course, chestId) + "/publish", null,
                as(PROFESSOR_ROLE, PROFESSOR));
        assertThat(published.getStatusCode().value()).as("publish (body %s)", published.getBody()).isEqualTo(200);
        return chestId;
    }

    private long buy(String course, long chestId, String key, String studentId) {
        ResponseEntity<String> response = send(HttpMethod.POST,
                "/api/market/courses/" + course + "/catalog/chests/" + chestId + "/orders",
                "{\"idempotency_key\": \"" + key + "\"}", student(studentId));
        assertThat(response.getStatusCode().value()).as("buy (body %s)", response.getBody()).isEqualTo(202);
        return read(response).path("order_id").asLong();
    }

    /**
     * Saves a chest order waiting for its hold, with its draw, as the purchase leaves it.
     */
    private long savedOrderBeforeTheHold(String course, long chestId) {
        ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity prize = prizesOf(chestId).get(0);
        ar.edu.utn.frc.tup.p4.entities.OrderEntity order = orderRepository.saveAndFlush(
                ar.edu.utn.frc.tup.p4.entities.OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                        .orderRef(java.util.UUID.randomUUID())
                        .courseId(course).studentId(TestUsers.id(STUDENT))
                        .orderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST).chestId(chestId)
                        .offerName("Cofre de lectura").itemType(prize.getItemSnapshot().getItemType()).quantity(1)
                        .appliedPrice(new java.math.BigDecimal("100.00")).status(OrderStatus.HOLD_REQUESTED)
                        .idempotencyKey(java.util.UUID.randomUUID().toString()).deleted(false).build());
        drawRepository.saveAndFlush(ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity.of(order.getId(),
                chestRepository.findById(chestId).orElseThrow(),
                new ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult(prize, prize.getRarity())));
        return order.getId();
    }

    private void awaitStatus(long orderId, OrderStatus status) {
        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(100)).untilAsserted(() ->
                assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(status));
    }

    private static JsonNode frame(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as("stream (body %s)", response.getBody()).isEqualTo(200);
        String data = response.getBody().lines().filter(line -> line.startsWith("data:")).findFirst().orElseThrow()
                .substring("data:".length());
        try {
            return JSON.readTree(data);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Not JSON: " + data, ex);
        }
    }

    private static void assertAbsent(JsonNode node, String field) {
        assertThat(node.path(field).isMissingNode() || node.path(field).isNull()).as("%s in %s", field, node).isTrue();
    }

    private static Consumer<HttpHeaders> student(String studentId) {
        return as("STUDENT", studentId);
    }
}
