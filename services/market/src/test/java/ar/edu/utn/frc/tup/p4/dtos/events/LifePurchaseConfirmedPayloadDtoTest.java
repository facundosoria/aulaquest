package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link LifePurchaseConfirmedPayloadDto} (US-5899, US-6268 T03).
 */
class LifePurchaseConfirmedPayloadDtoTest {

    private static final String ORDER_REF = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Given valid fields, when record is constructed, then accessors round-trip each value")
    void roundTripsEveryField() {
        LifePurchaseConfirmedPayloadDto payload = new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 1, 42L);

        assertThat(payload.studentId()).isEqualTo("usr-student-001");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.orderId()).isEqualTo(ORDER_REF);
        assertThat(payload.quantity()).isEqualTo(1);
        assertThat(payload.aggregateOrderId()).isEqualTo(42L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("studentId null or blank throws exception")
    void invalidStudentId_throwsException(String studentId) {
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                studentId, "COURSE_PROG4_2026", ORDER_REF, 1, 42L))
                .isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("courseId null or blank throws exception")
    void invalidCourseId_throwsException(String courseId) {
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", courseId, ORDER_REF, 1, 42L))
                .isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "c73e1c66-419b-4b21-b0db-6e65b7f1165d0"})
    @DisplayName("orderId null, blank or longer than 36 characters throws exception (US-6268 T03)")
    void invalidOrderId_throwsException(String orderId) {
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", orderId, 1, 42L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("orderId");
    }

    @Test
    @DisplayName("orderId of exactly 36 characters (a canonical UUID) is accepted")
    void canonicalUuidOrderId_isAccepted() {
        assertThat(ORDER_REF).hasSize(ExternalId.MAX_LENGTH);
        assertThat(new LifePurchaseConfirmedPayloadDto("usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 1, 42L)
                .orderId()).isEqualTo(ORDER_REF);
    }

    @Test
    @DisplayName("aggregateOrderId null throws exception")
    void nullAggregateOrderId_throwsException() {
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 1, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("quantity null or less than 1 throws exception")
    void invalidQuantity_throwsException() {
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, null, 42L))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("quantity must not be null");

        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 0, 42L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quantity must be greater than or equal to 1");

        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, -1, 42L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quantity must be greater than or equal to 1");
    }

    @Test
    @DisplayName("Serialization outputs the 4 wire fields in order and never the internal aggregateOrderId")
    void serialization_respectsJsonPropertyOrder() throws Exception {
        LifePurchaseConfirmedPayloadDto payload = new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 1, 42L);

        String json = objectMapper.writeValueAsString(payload);

        assertThat(json).isEqualTo(
                "{\"student_id\":\"usr-student-001\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"order_id\":\"" + ORDER_REF + "\",\"quantity\":1}");
    }

    @Test
    @DisplayName("The outbox aggregate id is the internal order id")
    void aggregateOrderIdIsInternalId() {
        OrderScopedPayload payload = new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 1, 42L);

        assertThat(payload.aggregateOrderId()).isEqualTo(42L);
    }

    @org.junit.jupiter.api.Test
    @DisplayName("studentId or courseId longer than 36 characters (Accounting's limit) throws exception (US-6268 T03)")
    void tooLongStudentOrCourseId_throwsException() {
        String tooLong = "x".repeat(37);

        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto(tooLong, "COURSE_PROG4_2026", ORDER_REF, 1, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("studentId");
        assertThatThrownBy(() -> new LifePurchaseConfirmedPayloadDto("usr-student-001", tooLong, ORDER_REF, 1, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("courseId");
    }
}
