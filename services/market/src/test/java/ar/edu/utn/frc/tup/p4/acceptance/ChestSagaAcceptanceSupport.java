package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Helpers for the tests that run the chest purchase saga over HTTP with the mock transport
 * (US-12004 T04 and T05): publishing a chest, buying it, waiting for a status and reading the
 * outbox of an order.
 */
abstract class ChestSagaAcceptanceSupport extends ChestAcceptanceSupport {

    /** Student whose saga completes. */
    protected static final String STUDENT = "student-chest-saga";

    /** Student whose item is never credited. */
    protected static final String WAITING_ITEM = MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID;

    @Autowired
    protected ChestOrderDrawRepository drawRepository;

    @Autowired
    protected OutboxEventRepository outboxRepository;


    protected long publishedChest(String course, String prize) {
        return publishedChest(course, null, prize);
    }

    protected long publishedChest(String course, String limit, String prize) {
        String body = "{\"name\": \"Cofre de la saga\", \"coin_price\": 100"
                + (limit == null ? "" : ", \"purchase_limit\": " + limit)
                + ", \"prizes\": [" + prize + "]}";
        long chestId = id(body(created(course, body)));
        ResponseEntity<String> published = send(HttpMethod.POST, chest(course, chestId) + "/publish", null,
                as(PROFESSOR_ROLE, PROFESSOR));
        assertThat(published.getStatusCode().value()).as("publish (body %s)", published.getBody()).isEqualTo(200);
        return chestId;
    }

    protected static String rarePrize(Long offerId, String rarity) {
        return "{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + offerId + ", \"rarity\": \"" + rarity + "\"}";
    }

    protected ResponseEntity<String> purchase(String course, long chestId, String key, String studentId) {
        return send(HttpMethod.POST, "/api/market/courses/" + course + "/catalog/chests/" + chestId + "/orders",
                "{\"idempotency_key\": \"" + key + "\"}", as("STUDENT", studentId));
    }

    protected long buy(String course, long chestId, String key, String studentId) {
        ResponseEntity<String> response = purchase(course, chestId, key, studentId);
        assertThat(response.getStatusCode().value()).as("buy (body %s)", response.getBody()).isEqualTo(202);
        return read(response).path("order_id").asLong();
    }

    protected void awaitStatus(long orderId, OrderStatus status) {
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(100)).untilAsserted(() ->
                assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(status));
    }

    protected List<OutboxEventEntity> events(long orderId, String type) {
        return outboxRepository.findByAggregateIdAndEventType(orderId, type);
    }

    protected OutboxEventEntity single(long orderId, String type) {
        List<OutboxEventEntity> found = events(orderId, type).stream()
                .sorted(Comparator.comparing(OutboxEventEntity::getCreatedAt)).toList();
        assertThat(found).as("%s of order %s", type, orderId).hasSize(1);
        return found.get(0);
    }

    protected static JsonNode payload(OutboxEventEntity event) {
        try {
            JsonNode root = JSON.readTree(event.getPayload());
            return root.has("payload") ? root.path("payload") : root;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Not JSON: " + event.getPayload(), ex);
        }
    }
}
