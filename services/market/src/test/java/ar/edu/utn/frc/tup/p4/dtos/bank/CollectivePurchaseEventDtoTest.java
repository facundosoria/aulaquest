package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link CollectivePurchaseEventDto} (US-9475 T03).
 */
class CollectivePurchaseEventDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Serializes and deserializes correctly ignoring unknown properties")
    void shouldSerializeAndDeserialize() throws Exception {
        String json = """
                {
                    "correlation_id": "c-1",
                    "order_id": "5f0c2a3e-8a7b-4c1d-9e2f-1a2b3c4d5e6f",
                    "course_id": "COURSE-1",
                    "reason": "STUDENT_UNENROLLED",
                    "message": "student left course",
                    "total_amount": 250.00,
                    "hold_ids": ["h-1", "h-2"],
                    "unknown_field": "ignore_me"
                }
                """;

        CollectivePurchaseEventDto dto = objectMapper.readValue(json, CollectivePurchaseEventDto.class);

        assertThat(dto.correlationId()).isEqualTo("c-1");
        assertThat(dto.orderId()).isEqualTo("5f0c2a3e-8a7b-4c1d-9e2f-1a2b3c4d5e6f");
        assertThat(dto.courseId()).isEqualTo("COURSE-1");
        assertThat(dto.reason()).isEqualTo("STUDENT_UNENROLLED");
        assertThat(dto.message()).isEqualTo("student left course");
        assertThat(dto.totalAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(dto.holdIds()).containsExactly("h-1", "h-2");
    }
}
