package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Test helper for US-1051 T04: reads an order's purchase notices from the
 * outbox and checks them against the purchase notice contract version 1
 * (envelope, topic, field names and values).
 */
final class PurchaseNoticeContract {

    /**
     * The six envelope fields of the platform and the organization_id Market adds (identity adoption, B3).
     */
    static final Set<String> ENVELOPE_FIELDS = Set.of("event_id", "event_type", "event_version", "timestamp",
            "producer", "organization_id", "payload");

    /**
     * Payload fields of {@code PURCHASE_CONFIRMED}.
     */
    static final Set<String> CONFIRMED_FIELDS = Set.of("order_id", "student_id", "course_id", "offer_id",
            "offer_name", "item_type", "quantity", "amount", "hold_id", "confirmed_at");

    /**
     * Payload fields of {@code PURCHASE_FAILED}.
     */
    static final Set<String> FAILED_FIELDS = Set.of("order_id", "student_id", "course_id", "offer_id",
            "offer_name", "item_type", "quantity", "reason", "failed_at");

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);

    private PurchaseNoticeContract() {
    }

    /**
     * Returns the purchase notice rows written for an order.
     *
     * @param repository outbox repository
     * @param orderId persisted order identifier
     * @return the order's {@code PURCHASE_*} rows
     */
    static List<OutboxEventEntity> noticeRowsOf(OutboxEventRepository repository, Long orderId) {
        return repository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .filter(row -> row.getEventType().startsWith("PURCHASE_"))
                .toList();
    }

    /**
     * Asserts the order has exactly one notice of the given type, waits until
     * the mock transport records it as delivered, and checks the contract
     * envelope and payload. Returns the payload for case-specific checks.
     *
     * @param repository outbox repository
     * @param mapper application object mapper
     * @param order the closed order
     * @param eventType expected notice type
     * @return the notice payload
     * @throws Exception when the stored JSON cannot be parsed
     */
    static JsonNode singleNotice(OutboxEventRepository repository, ObjectMapper mapper, OrderEntity order,
            String eventType) throws Exception {
        assertThat(noticeRowsOf(repository, order.getId())).singleElement()
                .satisfies(row -> {
                    assertThat(row.getEventType()).isEqualTo(eventType);
                    assertThat(row.getTopic()).isEqualTo("market.events");
                });
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL)
                .until(() -> noticeRowsOf(repository, order.getId()).get(0).isProcessed());

        JsonNode envelope = mapper.readTree(noticeRowsOf(repository, order.getId()).get(0).getPayload());
        assertThat(fieldNames(envelope)).containsExactlyInAnyOrderElementsOf(ENVELOPE_FIELDS);
        assertThat(envelope.get("event_type").asText()).isEqualTo(eventType);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("market-service");

        JsonNode payload = envelope.get("payload");
        Set<String> expectedFields = "PURCHASE_CONFIRMED".equals(eventType) ? CONFIRMED_FIELDS : FAILED_FIELDS;
        assertThat(fieldNames(payload)).containsExactlyInAnyOrderElementsOf(expectedFields);
        assertThat(payload.get("order_id").asText()).isEqualTo(order.getOrderRef().toString());
        assertThat(payload.get("student_id").asText()).isEqualTo(order.getStudentId());
        assertThat(payload.get("course_id").asText()).isEqualTo(order.getCourseId());
        assertThat(payload.get("offer_id").asText()).isEqualTo(String.valueOf(order.getOfferId()));
        assertThat(payload.get("offer_name").asText()).isEqualTo(order.getOfferName());
        assertThat(payload.get("item_type").asText()).isEqualTo(order.getItemType().name());
        assertThat(payload.get("quantity").asInt()).isEqualTo(order.getQuantity());
        String at = payload.has("confirmed_at") ? "confirmed_at" : "failed_at";
        assertThat(Instant.parse(payload.get(at).asText())).isNotNull();
        return payload;
    }

    /**
     * Asserts a {@code PURCHASE_FAILED} notice with the given reason.
     *
     * @param repository outbox repository
     * @param mapper application object mapper
     * @param order the closed order
     * @param reason expected normalized reason
     * @throws Exception when the stored JSON cannot be parsed
     */
    static void assertFailedNotice(OutboxEventRepository repository, ObjectMapper mapper, OrderEntity order,
            String reason) throws Exception {
        assertThat(singleNotice(repository, mapper, order, "PURCHASE_FAILED").get("reason").asText())
                .isEqualTo(reason);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
