package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link BankHoldRequestDto} (US-138 T07, design D3;
 * bank-hold "Hold request payload"). {@code orderType} literal confirmed
 * against the Grupo 08/Accounting handoff document (Q1).
 */
class BankHoldRequestDtoTest {

    @Test
    @DisplayName("Given every field, when the record is constructed, then its accessors round-trip each value")
    void constructorRoundTripsAllFields() {
        BigDecimal amount = new BigDecimal("350.00");

        BankHoldRequestDto request = new BankHoldRequestDto(
                "42", "usr-student-001", "COURSE_PROG4_2026", "DIRECT_PURCHASE", amount, null);

        assertThat(request.orderId()).isEqualTo("42");
        assertThat(request.studentId()).isEqualTo("usr-student-001");
        assertThat(request.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(request.orderType()).isEqualTo("DIRECT_PURCHASE");
        assertThat(request.amount()).isEqualByComparingTo(amount);
    }

    @Test
    @DisplayName("Given the record, when its components are inspected, then it carries ttlSeconds but no currency nor commandId (US-9472 T01)")
    void recordCarriesTtlSecondsButNoCurrency() {
        RecordComponent[] components = BankHoldRequestDto.class.getRecordComponents();

        assertThat(Arrays.stream(components).map(RecordComponent::getName))
                .contains("ttlSeconds")
                .doesNotContain("currency", "commandId");
    }

    @Test
    @DisplayName("Given no ttlSeconds, when serialized with the outbox mapper, then the payload has no ttl_seconds key (US-9472 T01)")
    void serializationOmitsTtlSecondsWhenNull() throws Exception {
        ObjectMapper mapper = new MappersConfig().objectMapper();
        BankHoldRequestDto request = new BankHoldRequestDto(
                "1", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(request));

        assertThat(json.has("ttl_seconds")).isFalse();
        assertThat(json.has("ttlSeconds")).isFalse();
    }

    @Test
    @DisplayName("Given a ttlSeconds, when serialized with the outbox mapper, then ttl_seconds travels and reads back (US-9472 T01)")
    void serializationCarriesTtlSecondsWhenInformed() throws Exception {
        ObjectMapper mapper = new MappersConfig().objectMapper();
        BankHoldRequestDto request = new BankHoldRequestDto(
                "1", "student", "course", "COLLECTIVE_PURCHASE", BigDecimal.TEN, 3600L);

        String json = mapper.writeValueAsString(request);

        assertThat(mapper.readTree(json).get("ttl_seconds").asLong()).isEqualTo(3600L);
        assertThat(json).doesNotContain("ttlSeconds");
        assertThat(mapper.readValue(json, BankHoldRequestDto.class)).isEqualTo(request);
    }

    @Test
    @DisplayName("Given two records with the same field values, when compared, then they are equal (record identity)")
    void recordsWithSameFieldsAreEqual() {
        BankHoldRequestDto first = new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null);
        BankHoldRequestDto second = new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null);

        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("Given a canonical UUID orderId (36 characters), when constructed, then it is accepted (US-6268 T03)")
    void acceptsCanonicalUuidOrderId() {
        String orderRef = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";

        assertThat(new BankHoldRequestDto(orderRef, "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null).orderId())
                .isEqualTo(orderRef);
    }

    @Test
    @DisplayName("Given an orderId longer than 36 characters, null or blank, when constructed, then it is rejected (US-6268 T03)")
    void rejectsInvalidOrderId() {
        assertThatThrownBy(() -> new BankHoldRequestDto("c73e1c66-419b-4b21-b0db-6e65b7f1165d0", "student", "course",
                "DIRECT_PURCHASE", BigDecimal.TEN, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto(" ", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto(null, "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Given a studentId or courseId longer than 36 characters, when constructed, then it is rejected (US-6268 T03)")
    void rejectsTooLongStudentOrCourseId() {
        String tooLong = "x".repeat(37);

        assertThatThrownBy(() -> new BankHoldRequestDto("1", tooLong, "course", "DIRECT_PURCHASE", BigDecimal.TEN, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", tooLong, "DIRECT_PURCHASE", BigDecimal.TEN, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Given a non-AI hold, when serialized, then neither offer_id nor credits_quantity travels (B8)")
    void nonAiHoldOmitsPurchaseReference() throws Exception {
        ObjectMapper mapper = new MappersConfig().objectMapper();
        BankHoldRequestDto request = new BankHoldRequestDto(
                "1", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(request));

        assertThat(request.offerId()).isNull();
        assertThat(request.creditsQuantity()).isNull();
        assertThat(json.has("offer_id")).isFalse();
        assertThat(json.has("credits_quantity")).isFalse();
    }

    @Test
    @DisplayName("Given an AI credits hold, when serialized, then offer_id and credits_quantity travel in snake_case (B8)")
    void aiHoldCarriesPurchaseReference() throws Exception {
        ObjectMapper mapper = new MappersConfig().objectMapper();
        BankHoldRequestDto request = new BankHoldRequestDto(
                "1", "student", "course", "DIRECT_PURCHASE", BigDecimal.TEN, null, "42", 500);

        String raw = mapper.writeValueAsString(request);
        JsonNode json = mapper.readTree(raw);

        assertThat(json.get("offer_id").asText()).isEqualTo("42");
        assertThat(json.get("credits_quantity").asInt()).isEqualTo(500);
        assertThat(raw).doesNotContain("offerId", "creditsQuantity");
        assertThat(mapper.readValue(raw, BankHoldRequestDto.class)).isEqualTo(request);
    }

    @Test
    @DisplayName("Given only one of offer_id or credits_quantity, when constructed, then it is rejected (B8)")
    void rejectsHalfPurchaseReference() {
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, "42", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, null, 500)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Given a blank or too long offer_id, or a non-positive credits_quantity, when constructed, then it is rejected (B8)")
    void rejectsInvalidPurchaseReference() {
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, " ", 500)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, "9".repeat(65), 500)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, "42", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new BankHoldRequestDto("1", "student", "course", "DIRECT_PURCHASE",
                BigDecimal.TEN, null, "9".repeat(64), 1).offerId()).hasSize(64);
    }
}
