package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Buying a chest over HTTP (US-12004 T04 / Task #12019): the endpoint, idempotency (CA1), the
 * limit before the order and the hold (CA3, BDD 3), the chest checks and what the order stores.
 * The chests are created and published through the professor's endpoints. Banco never answers in
 * this context, so an accepted order stays waiting for its hold.
 */
@DisplayName("US-12004 T04: el alumno compra un cofre")
class ChestPurchaseAcceptanceTest extends ChestAcceptanceSupport {

    /** Student of every active course of the stub. */
    private static final String STUDENT = "student-chest-buyer";

    private static final String HOLD_CREATE = "HOLD_CREATE_REQUESTED";

    @Autowired
    private ChestOrderDrawRepository drawRepository;

    @Autowired
    private OutboxEventRepository outboxRepository;

    // ------------------------------------------------------------------ endpoint

    @Test
    @DisplayName("Compra aceptada: 202 con order_kind CHEST, chest_id, sin offer_id ni premio, y el hold pedido")
    void purchase_should_beAccepted_withoutThePrize() {
        String course = course("accepted");
        long chestId = publishedChest(course, "Cofre de la semana", 150, null, shieldPrize(course, "EPIC"));

        ResponseEntity<String> response = buy(course, chestId, "k-accepted");

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(202);
        JsonNode order = read(response);
        assertThat(order.path("order_kind").asText()).isEqualTo("CHEST");
        assertThat(order.path("chest_id").asLong()).isEqualTo(chestId);
        assertThat(order.path("offer_id").isNull()).isTrue();
        assertThat(order.path("status").asText()).isEqualTo("PROCESSING");
        assertThat(order.path("sse_stream_url").asText()).endsWith("/orders/stream/" + order.path("order_id").asText());
        assertThat(response.getBody()).doesNotContain("drawn_prize").doesNotContain("rarity");
        long orderId = order.path("order_id").asLong();
        assertThat(outboxRepository.findByAggregateIdAndEventType(orderId, HOLD_CREATE)).hasSize(1);
    }

    @Test
    @DisplayName("Lo que guarda la orden y su sorteo")
    void purchase_should_storeTheOrderAndItsDraw() {
        String course = course("stored");
        long chestId = publishedChest(course, "Cofre de la semana", 150, null, shieldPrize(course, "EPIC"));

        long orderId = read(buy(course, chestId, "k-stored")).path("order_id").asLong();

        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderKind()).isEqualTo(OrderKind.CHEST);
        assertThat(order.getChestId()).isEqualTo(chestId);
        assertThat(order.getOfferId()).isNull();
        assertThat(order.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(order.getOfferName()).isEqualTo("Cofre de la semana");
        assertThat(order.getQuantity()).isEqualTo(1);
        assertThat(order.getAppliedPrice()).isEqualByComparingTo(new BigDecimal("150"));
        assertThat(order.getIconShape()).isNull();
        assertThat(order.getStudentId()).isEqualTo(TestUsers.id(STUDENT));
        ChestOrderDrawEntity draw = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow();
        ChestRewardEntity prize = prizesOf(chestId).get(0);
        assertThat(draw.getRewardId()).isEqualTo(prize.getId());
        assertThat(draw.getChestName()).isEqualTo("Cofre de la semana");
        assertThat(draw.getRarity().name()).isEqualTo("EPIC");
        assertThat(draw.getItemSnapshot()).usingRecursiveComparison().isEqualTo(prize.getItemSnapshot());
    }

    @Test
    @DisplayName("Sin idempotency_key: 400 y no se crea la orden")
    void purchase_withoutKey_should_beBadRequest() {
        String course = course("no-key");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));

        ResponseEntity<String> response = send(HttpMethod.POST, purchasePath(course, chestId), "{}", student());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(ordersOf(chestId)).isEmpty();
    }

    @Test
    @DisplayName("Un PROFESSOR no puede comprar un cofre: 403")
    void professor_should_beForbidden() {
        String course = course("professor");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));

        ResponseEntity<String> response = send(HttpMethod.POST, purchasePath(course, chestId), keyBody("k-prof"),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertThat(response.getStatusCode().value()).isEqualTo(403);
        assertThat(ordersOf(chestId)).isEmpty();
    }

    // ------------------------------------------------------------------ CA1

    @Test
    @DisplayName("CA1: la misma clave devuelve la misma orden con el mismo premio y un solo sorteo")
    void sameKey_should_returnTheSameOrderAndPrize() {
        String course = course("ca1");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"),
                shieldPrize(course, "RARE"), shieldPrize(course, "EPIC"));

        JsonNode first = read(buy(course, chestId, "k-ca1"));
        ResponseEntity<String> retry = buy(course, chestId, "k-ca1");

        assertThat(retry.getStatusCode().value()).isEqualTo(202);
        assertThat(read(retry).path("order_id").asLong()).isEqualTo(first.path("order_id").asLong());
        assertThat(ordersOf(chestId)).hasSize(1);
        long orderId = first.path("order_id").asLong();
        assertThat(drawRepository.findAll().stream().filter(d -> d.getOrderId().equals(orderId))).hasSize(1);
        assertThat(outboxRepository.findByAggregateIdAndEventType(orderId, HOLD_CREATE)).hasSize(1);
    }

    @Test
    @DisplayName("La misma clave con otro cofre: 409")
    void sameKey_withAnotherChest_should_conflict() {
        String course = course("key-2-chests");
        long first = publishedChest(course, "Cofre A", 100, null, shieldPrize(course, "COMMON"));
        long second = publishedChest(course, "Cofre B", 100, null, shieldPrize(course, "COMMON"));
        assertThat(buy(course, first, "k-two-chests").getStatusCode().value()).isEqualTo(202);

        assertProblem(buy(course, second, "k-two-chests"), 409, "idempotency-key-conflict");
        assertThat(ordersOf(second)).isEmpty();
    }

    @Test
    @DisplayName("La misma clave para un cofre y después para una oferta: 409")
    void sameKey_chestThenOffer_should_conflict() {
        String course = course("key-c-o");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));
        Long offerId = shield(course, 40);
        assertThat(buy(course, chestId, "k-chest-offer").getStatusCode().value()).isEqualTo(202);

        assertProblem(buyOffer(course, offerId, "k-chest-offer"), 409, "idempotency-key-conflict");
        assertThat(orderRepository.findAll().stream().filter(o -> offerId.equals(o.getOfferId()))).isEmpty();
    }

    @Test
    @DisplayName("La misma clave para una oferta y después para un cofre: 409")
    void sameKey_offerThenChest_should_conflict() {
        String course = course("key-o-c");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));
        Long offerId = shield(course, 40);
        assertThat(buyOffer(course, offerId, "k-offer-chest").getStatusCode().value()).isEqualTo(202);

        assertProblem(buy(course, chestId, "k-offer-chest"), 409, "idempotency-key-conflict");
        assertThat(ordersOf(chestId)).isEmpty();
    }

    // ------------------------------------------------------------------ CA3 / BDD 3

    @Test
    @DisplayName("CA3 / BDD 3: con el límite de 1 por día usado, 422 sin orden ni hold")
    void limitUsed_should_rejectWithoutOrderOrHold() {
        String course = course("limit");
        long chestId = publishedChest(course, "Cofre", 100, "{\"max_per_student\": 1, \"period\": \"DAY\"}",
                shieldPrize(course, "COMMON"));
        assertThat(buy(course, chestId, "k-limit-1").getStatusCode().value()).isEqualTo(202);

        ResponseEntity<String> second = buy(course, chestId, "k-limit-2");

        assertProblem(second, 422, "chest-limit-reached");
        assertThat(read(second).path("code").asText()).isEqualTo("MARKET_CHEST_LIMIT_REACHED");
        assertThat(ordersOf(chestId)).hasSize(1);
        assertThat(drawRepository.findAll().stream().filter(d -> d.getChestId().equals(chestId))).hasSize(1);
    }

    @Test
    @DisplayName("Una orden rechazada por Banco devuelve el cupo")
    void rejectedOrder_should_giveTheQuotaBack() {
        String course = course("limit-back");
        long chestId = publishedChest(course, "Cofre", 100, "{\"max_per_student\": 1, \"period\": \"DAY\"}",
                shieldPrize(course, "COMMON"));
        String poor = ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID;
        ResponseEntity<String> first = send(HttpMethod.POST, purchasePath(course, chestId), keyBody("k-back-1"),
                as("STUDENT", poor));
        long orderId = read(first).path("order_id").asLong();
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                        .isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.REJECTED_INSUFFICIENT_FUNDS));

        ResponseEntity<String> second = send(HttpMethod.POST, purchasePath(course, chestId), keyBody("k-back-2"),
                as("STUDENT", poor));

        assertThat(second.getStatusCode().value()).as("body %s", second.getBody()).isEqualTo(202);
    }

    // ------------------------------------------------------------------ chest checks

    @Test
    @DisplayName("Cofre despublicado entre la vista y la compra: 404")
    void deactivatedChest_should_beNotFound() {
        String course = course("deactivated");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));
        assertThat(send(HttpMethod.POST, chest(course, chestId) + "/deactivate", null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(200);

        assertProblem(buy(course, chestId, "k-deactivated"), 404, CHEST_NOT_FOUND);
        assertThat(ordersOf(chestId)).isEmpty();
    }

    @Test
    @DisplayName("Cofre borrado, en borrador, de otro curso o inexistente: 404")
    void unavailableChests_should_beNotFound() {
        String course = course("unavailable");
        long draft = id(body(created(course, chestBody("Borrador", 100, shieldPrize(course, "COMMON")))));
        long deleted = publishedChest(course, "Borrado", 100, null, shieldPrize(course, "COMMON"));
        chestRepository.findById(deleted).ifPresent(chest -> {
            chest.setDeleted(true);
            chestRepository.saveAndFlush(chest);
        });
        String other = course("foreign");
        long foreign = publishedChest(other, "Ajeno", 100, null, shieldPrize(other, "COMMON"));

        for (long chestId : List.of(draft, deleted, foreign, Long.MAX_VALUE)) {
            assertProblem(buy(course, chestId, "k-unavailable-" + chestId), 404, CHEST_NOT_FOUND);
        }
        assertThat(orderRepository.findAll().stream().filter(o -> course.equals(o.getCourseId()))).isEmpty();
    }

    @Test
    @DisplayName("Cofre sin nada que sortear: 404 sin orden ni hold")
    void nothingToDraw_should_beNotFound() {
        String course = course("nothing");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));
        chestRepository.findById(chestId).ifPresent(chest -> {
            chest.setWeightCommon(0);
            chestRepository.saveAndFlush(chest);
        });

        assertProblem(buy(course, chestId, "k-nothing"), 404, CHEST_NOT_FOUND);
        assertThat(ordersOf(chestId)).isEmpty();
    }

    @Test
    @DisplayName("El profesor no puede armar un cofre con un premio boost TTL con el flag apagado: 400")
    void ttlBoostPrize_should_beRejected_whenTheChestIsCreated() {
        String course = course("ttl-create");
        Long ttlOffer = ttlOffer(course);

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course),
                chestBody("Cofre", 100, shieldPrize(course, "COMMON"), rarePrize(ttlOffer, "RARE")),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(response.getBody()).contains("prizes[1].source_offer_id");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("Un cofre guardado antes con un premio boost TTL: la compra da 409 ttl-boost-unavailable")
    void storedTtlBoostPrize_should_conflict() {
        String course = course("ttl");
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"),
                shieldPrize(course, "RARE"));
        ChestRewardEntity second = prizesOf(chestId).get(1);
        second.setItemSnapshot(AuctionItemSnapshot.fromOffer(
                offerRepository.findById(ttlOffer(course)).orElseThrow()));
        rewardRepository.saveAndFlush(second);

        assertProblem(buy(course, chestId, "k-ttl"), 409, "ttl-boost-unavailable");
        assertThat(ordersOf(chestId)).isEmpty();
    }

    private Long ttlOffer(String course) {
        return saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.BOOST_XP).customName("Boost TTL")
                .coinPrice(30).multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL).durationMinutes(60)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME).active(true).deleted(false).build());
    }

    @Test
    @DisplayName("Oferta de origen borrada: la compra se acepta con la copia")
    void deletedSourceOffer_should_stillSell() {
        String course = course("source-deleted");
        Long offerId = shield(course, 10);
        long chestId = publishedChest(course, "Cofre", 100, null, rarePrize(offerId, "COMMON"));
        CourseCatalogOfferEntity offer = offerRepository.findById(offerId).orElseThrow();
        offer.setDeleted(true);
        offer.setActive(false);
        offerRepository.saveAndFlush(offer);

        ResponseEntity<String> response = buy(course, chestId, "k-source-deleted");

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(202);
        long orderId = read(response).path("order_id").asLong();
        assertThat(drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow().getItemSnapshot().getCharges()).isEqualTo(3);
    }

    @ParameterizedTest(name = "premio {0} después de la compra")
    @ValueSource(strings = {"editado", "borrado"})
    @DisplayName("Un premio editado o borrado después de la compra no cambia el sorteo guardado")
    void prizeChangedAfterThePurchase_should_keepTheStoredDraw(String change) {
        String course = course("prize-" + change);
        long chestId = publishedChest(course, "Cofre", 100, null, shieldPrize(course, "COMMON"));
        long orderId = read(buy(course, chestId, "k-prize-" + change)).path("order_id").asLong();
        ChestRewardEntity prize = prizesOf(chestId).get(0);
        if ("editado".equals(change)) {
            prize.setItemSnapshot(prize.getItemSnapshot().toBuilder().charges(5).itemName("Otro").build());
        } else {
            prize.setDeleted(true);
        }
        rewardRepository.saveAndFlush(prize);

        ChestOrderDrawEntity draw = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow();
        assertThat(draw.getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(draw.getRewardName()).isEqualTo(draw.getItemSnapshot().getItemName()).isNotEqualTo("Otro");
    }

    @Test
    @DisplayName("Un premio de vida guarda sus vidas como cantidad, sin consultar el tope")
    void lifePrize_should_storeItsLives() {
        String course = course("life");
        Long lifeOffer = saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.LIFE).customName("Dos vidas")
                .coinPrice(30).livesGranted(2).active(true).deleted(false).build());
        long chestId = publishedChest(course, "Cofre de vidas", 100, null, rarePrize(lifeOffer, "COMMON"));

        ResponseEntity<String> response = buy(course, chestId, "k-life");

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(202);
        OrderEntity order = orderRepository.findById(read(response).path("order_id").asLong()).orElseThrow();
        assertThat(order.getItemType()).isEqualTo(ItemType.LIFE);
        assertThat(order.getQuantity()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ helpers

    private long publishedChest(String course, String name, int price, String limit, String... prizes) {
        String body = "{\"name\": \"" + name + "\", \"coin_price\": " + price
                + (limit == null ? "" : ", \"purchase_limit\": " + limit)
                + ", \"prizes\": [" + String.join(", ", prizes) + "]}";
        long chestId = id(body(created(course, body)));
        ResponseEntity<String> published = send(HttpMethod.POST, chest(course, chestId) + "/publish", null,
                as(PROFESSOR_ROLE, PROFESSOR));
        assertThat(published.getStatusCode().value()).as("publish (body %s)", published.getBody()).isEqualTo(200);
        return chestId;
    }

    private String shieldPrize(String course, String rarity) {
        return rarePrize(shield(course, 10), rarity);
    }

    private static String rarePrize(Long offerId, String rarity) {
        return "{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + offerId + ", \"rarity\": \"" + rarity + "\"}";
    }

    private ResponseEntity<String> buy(String course, long chestId, String key) {
        return send(HttpMethod.POST, purchasePath(course, chestId), keyBody(key), student());
    }

    private ResponseEntity<String> buyOffer(String course, Long offerId, String key) {
        return send(HttpMethod.POST, "/api/market/courses/" + course + "/orders",
                "{\"offer_id\": " + offerId + ", \"idempotency_key\": \"" + key + "\"}", student());
    }

    private static String keyBody(String key) {
        return "{\"idempotency_key\": \"" + key + "\"}";
    }

    private static String purchasePath(String course, long chestId) {
        return "/api/market/courses/" + course + "/catalog/chests/" + chestId + "/orders";
    }

    private static Consumer<HttpHeaders> student() {
        return as("STUDENT", STUDENT);
    }

    private List<OrderEntity> ordersOf(long chestId) {
        return orderRepository.findAll().stream().filter(order -> Long.valueOf(chestId).equals(order.getChestId()))
                .toList();
    }
}
