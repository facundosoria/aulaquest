package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@code PURCHASE_REFUND_REQUESTED} as Mercado writes it (tpi-market#375,
 * tpi-accounting#467 AsyncAPI 2.29.0).
 */
@DisplayName("PURCHASE_REFUND_REQUESTED: outbox row and payload rules")
class OutboxPurchaseRefundClientTest {

    private static final String ORDER_ID = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final String HOLD_ID = "5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11";
    private static final String STUDENT = "11111111-1111-1111-1111-111111111111";
    private static final String COURSE = "course-ai-101";

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final ObjectMapper mapper = new MappersConfig().objectMapper();
    private final MessagingProperties properties = new MessagingProperties();
    private final OutboxPurchaseRefundClient client = new OutboxPurchaseRefundClient(
            new OutboxWriter(repository, mapper), properties);

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private static PurchaseRefundRequestedPayloadDto request(String llmOrderStatus) {
        return new PurchaseRefundRequestedPayloadDto(ORDER_ID, STUDENT, COURSE, HOLD_ID, new BigDecimal("250.00"),
                "AI_CREDITS_NOT_DELIVERED", llmOrderStatus);
    }

    private OutboxEventEntity write(PurchaseRefundRequestedPayloadDto request, UUID eventId) {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        client.requestRefund(TestOrganizations.ORG_A, 9L, request, eventId);
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    @Nested
    @DisplayName("outbox row")
    class Row {

        @Test
        @DisplayName("is an AI credit order command on accounting.events, keyed by the account")
        void rowRouting() {
            UUID eventId = UUID.randomUUID();

            OutboxEventEntity row = write(request("CLOSED_UNDELIVERED"), eventId);

            assertThat(row.getId()).isEqualTo(eventId);
            assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_AI_CREDIT_ORDER);
            assertThat(row.getAggregateId()).isEqualTo(9L);
            assertThat(row.getMessageKey()).isEqualTo(STUDENT + ":" + COURSE);
            assertThat(row.getTopic()).isEqualTo("accounting.events");
            assertThat(row.getEventType()).isEqualTo("PURCHASE_REFUND_REQUESTED");
            assertThat(row.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
            assertThat(row.isProcessed()).isFalse();
        }

        @Test
        @DisplayName("carries the canonical envelope with the given event id and the organization")
        void envelope() throws Exception {
            UUID eventId = UUID.randomUUID();

            JsonNode envelope = mapper.readTree(write(request("CLOSED_UNDELIVERED"), eventId).getPayload());

            assertThat(envelope.path("event_id").asText()).isEqualTo(eventId.toString());
            assertThat(envelope.path("event_type").asText()).isEqualTo("PURCHASE_REFUND_REQUESTED");
            assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
            assertThat(envelope.path("producer").asText()).isEqualTo("market-service");
            assertThat(envelope.path("organization_id").asText()).isEqualTo(TestOrganizations.ORG_A.toString());
            assertThat(envelope.hasNonNull("timestamp")).isTrue();
        }

        @Test
        @DisplayName("payload has exactly the contract fields in snake_case")
        void payloadFields() throws Exception {
            JsonNode payload = mapper.readTree(write(request("CLOSED_UNDELIVERED"), UUID.randomUUID())
                    .getPayload()).path("payload");

            assertThat(payload.size()).isEqualTo(7);
            assertThat(payload.path("order_id").asText()).isEqualTo(ORDER_ID);
            assertThat(payload.path("student_id").asText()).isEqualTo(STUDENT);
            assertThat(payload.path("course_id").asText()).isEqualTo(COURSE);
            assertThat(payload.path("hold_id").asText()).isEqualTo(HOLD_ID);
            assertThat(payload.path("amount").decimalValue()).isEqualByComparingTo("250.00");
            assertThat(payload.path("reason").asText()).isEqualTo("AI_CREDITS_NOT_DELIVERED");
            assertThat(payload.path("llm_order_status").asText()).isEqualTo("CLOSED_UNDELIVERED");
            assertThat(payload.has("correlation_id")).isFalse();
            assertThat(payload.has("llmOrderStatus")).isFalse();
        }

        @Test
        @DisplayName("without an LLM state, llm_order_status is left out")
        void withoutLlmState_fieldIsOmitted() throws Exception {
            JsonNode payload = mapper.readTree(write(request(null), UUID.randomUUID()).getPayload()).path("payload");

            assertThat(payload.size()).isEqualTo(6);
            assertThat(payload.has("llm_order_status")).isFalse();
        }

        @Test
        @DisplayName("uses the configured Accounting commands topic")
        void configuredTopic() {
            properties.getTopics().setAccountingHoldsCommands("accounting.contract-test.events");

            assertThat(write(request(null), UUID.randomUUID()).getTopic()).isEqualTo("accounting.contract-test.events");
        }

        @Test
        @DisplayName("refuses to write outside a transaction")
        void requiresTransaction() {
            assertThatThrownBy(() -> client.requestRefund(TestOrganizations.ORG_A, 9L, request(null),
                    UUID.randomUUID())).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("active transaction");
            verifyNoInteractions(repository);
        }

        @Test
        @DisplayName("refuses a missing organization, payload or event id")
        void requiresArguments() {
            TransactionSynchronizationManager.setActualTransactionActive(true);

            assertThatThrownBy(() -> client.requestRefund(null, 9L, request(null), UUID.randomUUID()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> client.requestRefund(TestOrganizations.ORG_A, 9L, null, UUID.randomUUID()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> client.requestRefund(TestOrganizations.ORG_A, 9L, request(null), null))
                    .isInstanceOf(NullPointerException.class);
            verifyNoInteractions(repository);
        }
    }

    @Nested
    @DisplayName("payload rules")
    class Rules {

        private PurchaseRefundRequestedPayloadDto with(String orderId, String student, String course, String holdId,
                                                       String amount, String reason, String llmStatus) {
            return new PurchaseRefundRequestedPayloadDto(orderId, student, course, holdId,
                    amount == null ? null : new BigDecimal(amount), reason, llmStatus);
        }

        @ParameterizedTest(name = "order_id \"{0}\" rejected")
        @NullAndEmptySource
        @ValueSource(strings = {"42", "1-1-1-1-1", "C73E1C66-419B-4B21-B0DB-6E65B7F1165D", "not-a-uuid"})
        @DisplayName("order_id must be a canonical UUID")
        void orderIdMustBeCanonicalUuid(String orderId) {
            assertThatThrownBy(() -> with(orderId, STUDENT, COURSE, HOLD_ID, "1", "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @ParameterizedTest(name = "hold_id \"{0}\" rejected")
        @NullAndEmptySource
        @ValueSource(strings = {"hold-1", "5B0B5F8E-35A3-4A43-BF63-3A3C1F0E4B11"})
        @DisplayName("hold_id must be a canonical UUID")
        void holdIdMustBeCanonicalUuid(String holdId) {
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, holdId, "1", "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("student_id and course_id must be present and at most 36 characters")
        void accountIdsAreBounded() {
            assertThatThrownBy(() -> with(ORDER_ID, "", COURSE, HOLD_ID, "1", "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, null, HOLD_ID, "1", "r", null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> with(ORDER_ID, "s".repeat(37), COURSE, HOLD_ID, "1", "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatCode(() -> with(ORDER_ID, "s".repeat(36), "c".repeat(36), HOLD_ID, "1", "r", null))
                    .doesNotThrowAnyException();
        }

        @ParameterizedTest(name = "amount {0} rejected")
        @ValueSource(strings = {"0", "-1", "0.001", "10.555"})
        @DisplayName("amount must be positive with at most two decimals")
        void amountRules(String amount) {
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, amount, "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @ParameterizedTest(name = "amount {0} accepted")
        @ValueSource(strings = {"1", "0.01", "10.50", "10.500", "999999.99"})
        @DisplayName("amounts with up to two significant decimals are accepted")
        void amountsAccepted(String amount) {
            assertThatCode(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, amount, "r", null))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("a missing amount is rejected")
        void missingAmount() {
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, null, "r", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("reason must have 1 to 100 characters, never truncated")
        void reasonRules() {
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", null, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "  ", null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "r".repeat(101), null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatCode(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "r".repeat(100), null))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("llm_order_status, when present, must have 1 to 64 characters")
        void llmStatusRules() {
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "r", ""))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "r", "x".repeat(65)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatCode(() -> with(ORDER_ID, STUDENT, COURSE, HOLD_ID, "1", "r", "x".repeat(64)))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("isCanonicalUuid recognises only lower-case hyphenated UUIDs")
        void canonicalUuid() {
            assertThat(PurchaseRefundRequestedPayloadDto.isCanonicalUuid(ORDER_ID)).isTrue();
            assertThat(PurchaseRefundRequestedPayloadDto.isCanonicalUuid(ORDER_ID.toUpperCase())).isFalse();
            assertThat(PurchaseRefundRequestedPayloadDto.isCanonicalUuid("x")).isFalse();
            assertThat(PurchaseRefundRequestedPayloadDto.isCanonicalUuid(null)).isFalse();
        }
    }
}
