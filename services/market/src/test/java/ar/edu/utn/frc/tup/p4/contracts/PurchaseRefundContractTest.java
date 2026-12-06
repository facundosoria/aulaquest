package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxPurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.SagaEventParser;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * {@code PURCHASE_REFUND_REQUESTED} and its two answers against the fixtures
 * that mirror tpi-accounting's AsyncAPI 2.29.0 (PR #467).
 */
@DisplayName("Accounting contract: PURCHASE_REFUND_REQUESTED / PURCHASE_REFUNDED / PURCHASE_REFUND_REJECTED")
class PurchaseRefundContractTest {

    private static final String BASE = "/contracts/accounting/";

    private final ObjectMapper mapper = new MappersConfig().objectMapper();
    private final SagaEventParser parser = new SagaEventParser(mapper);

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = PurchaseRefundContractTest.class.getResourceAsStream(BASE + name)) {
            assertThat(in).as("fixture %s", name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new TreeSet<>();
        Iterator<String> it = node.fieldNames();
        it.forEachRemaining(names::add);
        return names;
    }

    @Test
    @DisplayName("the command Mercado writes has the same payload fields and values as the fixture")
    void commandMatchesFixture() throws Exception {
        JsonNode expected = mapper.readTree(fixture("purchase-refund-requested.json"));
        JsonNode expectedPayload = expected.path("payload");
        PurchaseRefundRequestedPayloadDto request = new PurchaseRefundRequestedPayloadDto(
                expectedPayload.path("order_id").asText(), expectedPayload.path("student_id").asText(),
                expectedPayload.path("course_id").asText(), expectedPayload.path("hold_id").asText(),
                expectedPayload.path("amount").decimalValue(), expectedPayload.path("reason").asText(),
                expectedPayload.path("llm_order_status").asText());
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxPurchaseRefundClient client = new OutboxPurchaseRefundClient(new OutboxWriter(repository, mapper),
                new MessagingProperties());
        TransactionSynchronizationManager.setActualTransactionActive(true);
        UUID organization = UUID.fromString(expected.path("organization_id").asText());

        client.requestRefund(organization, 3L, request, UUID.fromString(expected.path("event_id").asText()));

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        JsonNode written = mapper.readTree(captor.getValue().getPayload());
        assertThat(fieldNames(written)).isEqualTo(fieldNames(expected));
        assertThat(fieldNames(written.path("payload"))).isEqualTo(fieldNames(expectedPayload));
        assertThat(written.path("event_type").asText()).isEqualTo(expected.path("event_type").asText());
        assertThat(written.path("producer").asText()).isEqualTo(expected.path("producer").asText());
        assertThat(written.path("event_id").asText()).isEqualTo(expected.path("event_id").asText());
        assertThat(written.path("organization_id").asText()).isEqualTo(expected.path("organization_id").asText());
        for (String field : fieldNames(expectedPayload)) {
            if ("amount".equals(field)) {
                assertThat(written.path("payload").path(field).decimalValue())
                        .isEqualByComparingTo(expectedPayload.path(field).decimalValue());
            } else {
                assertThat(written.path("payload").path(field).asText())
                        .as(field).isEqualTo(expectedPayload.path(field).asText());
            }
        }
    }

    @Test
    @DisplayName("the fixture command parses back into a valid payload")
    void commandFixtureParses() throws Exception {
        EventEnvelope<PurchaseRefundRequestedPayloadDto> envelope =
                parser.parse(fixture("purchase-refund-requested.json"), PurchaseRefundRequestedPayloadDto.class);

        assertThat(envelope.eventType()).isEqualTo(OutboxPurchaseRefundClient.EVENT_TYPE);
        assertThat(envelope.payload().reason()).isEqualTo("AI_CREDITS_NOT_DELIVERED");
        assertThat(envelope.payload().amount()).isEqualByComparingTo("250.00");
    }

    @Test
    @DisplayName("PURCHASE_REFUNDED fixture: every field reaches the payload, correlated with the command")
    void refundedFixture() throws Exception {
        EventEnvelope<PurchaseRefundedPayloadDto> command = parser.parse(fixture("purchase-refund-requested.json"),
                PurchaseRefundedPayloadDto.class);
        EventEnvelope<PurchaseRefundedPayloadDto> envelope =
                parser.parse(fixture("purchase-refunded.json"), PurchaseRefundedPayloadDto.class);

        PurchaseRefundedPayloadDto payload = envelope.payload();
        assertThat(envelope.eventType()).isEqualTo("PURCHASE_REFUNDED");
        assertThat(payload.correlationId()).isEqualTo(command.eventId().toString());
        assertThat(payload.orderId()).isEqualTo("12345678-1234-4234-8234-123456789abc");
        assertThat(payload.holdId()).isEqualTo("5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11");
        assertThat(payload.studentId()).isEqualTo("student-1");
        assertThat(payload.courseId()).isEqualTo("course-1");
        assertThat(payload.amount()).isEqualByComparingTo("250.00");
        assertThat(payload.reversalEntryId()).isEqualTo("66666666-6666-4666-8666-666666666666");
        assertThat(payload.originalEntryId()).isEqualTo("77777777-7777-4777-8777-777777777777");
    }

    @Test
    @DisplayName("PURCHASE_REFUND_REJECTED fixture: correlation, hold and reason reach the payload")
    void rejectedFixture() throws Exception {
        EventEnvelope<PurchaseRefundRejectedPayloadDto> envelope =
                parser.parse(fixture("purchase-refund-rejected.json"), PurchaseRefundRejectedPayloadDto.class);

        PurchaseRefundRejectedPayloadDto payload = envelope.payload();
        assertThat(envelope.eventType()).isEqualTo("PURCHASE_REFUND_REJECTED");
        assertThat(payload.correlationId()).isEqualTo("44444444-4444-4444-8444-444444444444");
        assertThat(payload.orderId()).isEqualTo("12345678-1234-4234-8234-123456789abc");
        assertThat(payload.holdId()).isEqualTo("5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11");
        assertThat(payload.reason()).isEqualTo("HOLD_NOT_REFUNDABLE");
    }

    @Test
    @DisplayName("answers with unknown extra fields still parse (forward compatible)")
    void answersIgnoreUnknownFields() {
        String json = "{\"event_id\":\"99999999-9999-4999-8999-999999999999\",\"event_type\":\"PURCHASE_REFUNDED\","
                + "\"event_version\":1,\"timestamp\":\"2026-11-07T12:00:00Z\",\"producer\":\"accounting\","
                + "\"payload\":{\"correlation_id\":\"c\",\"order_id\":\"o\",\"hold_id\":\"h\",\"future\":true}}";

        EventEnvelope<PurchaseRefundedPayloadDto> envelope = parser.parse(json, PurchaseRefundedPayloadDto.class);

        assertThat(envelope.payload().orderId()).isEqualTo("o");
    }
}
