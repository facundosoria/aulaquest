package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for DTOs in {@link ar.edu.utn.frc.tup.p4.dtos.llm}.
 */
class LlmDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("LlmPoolDto round-trips correctly with snake_case json")
    void llmPoolDto_roundTrip() throws Exception {
        UUID poolId = UUID.randomUUID();
        LlmPoolDto pool = new LlmPoolDto(
                "b8-candidate-1",
                poolId,
                "OPEN",
                1L,
                "CREDITS_V1",
                1000000L,
                900000L,
                100000L,
                0L,
                0L,
                100000,
                9,
                null,
                null
        );

        String json = mapper.writeValueAsString(pool);
        assertThat(json).contains("\"contract_version\":\"b8-candidate-1\"",
                "\"capacity_pool_id\":\"" + poolId + "\"",
                "\"available_credits\":900000",
                "\"packages_available\":9");

        LlmPoolDto read = mapper.readValue(json, LlmPoolDto.class);
        assertThat(read).isEqualTo(pool);
    }

    @Test
    @DisplayName("LlmOrderDto and LlmDeliveryBlockDto round-trip correctly")
    void llmOrderDto_roundTrip() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LlmDeliveryBlockDto delivery = new LlmDeliveryBlockDto(100000L, 0L, 0L, 100000L, false);
        LlmOrderDto order = new LlmOrderDto(
                "b8-candidate-1",
                orderId,
                reservationId,
                poolId,
                orgId,
                "cohort-1",
                studentId,
                100000,
                "DELIVERED",
                "DELIVERED",
                null,
                2L,
                delivery
        );

        String json = mapper.writeValueAsString(order);
        assertThat(json).contains("\"order_id\":\"" + orderId + "\"",
                "\"credits_delivered\":100000",
                "\"backing_restricted\":false");

        LlmOrderDto read = mapper.readValue(json, LlmOrderDto.class);
        assertThat(read).isEqualTo(order);
    }

    @Test
    @DisplayName("Request DTOs serialize with expected snake_case wire properties")
    void requestDtos_serialization() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        LlmReserveRequestDto reserve = new LlmReserveRequestDto(
                orgId, "c1", "1", poolId, studentId, 10000);
        String reserveJson = mapper.writeValueAsString(reserve);
        assertThat(reserveJson).contains("\"organization_id\":", "\"cohort_id\":\"c1\"",
                "\"offer_id\":\"1\"", "\"credits_quantity\":10000");

        LlmLinkPoolRequestDto link = new LlmLinkPoolRequestDto(orgId, "c1", "1", 50000);
        String linkJson = mapper.writeValueAsString(link);
        assertThat(linkJson).contains("\"offer_id\":\"1\"", "\"credits_quantity\":50000");

        LlmDeliveryRequestDto delivery = new LlmDeliveryRequestDto(orgId, "c1", reservationId, "hld-1");
        String deliveryJson = mapper.writeValueAsString(delivery);
        assertThat(deliveryJson).contains("\"reservation_id\":", "\"hold_id\":\"hld-1\"");

        LlmCancelRequestDto cancel = new LlmCancelRequestDto(orgId, "c1", reservationId, null);
        String cancelJson = mapper.writeValueAsString(cancel);
        assertThat(cancelJson).contains("\"reservation_id\":");

        LlmClosureRequestDto closure = new LlmClosureRequestDto(orgId, "c1");
        String closureJson = mapper.writeValueAsString(closure);
        assertThat(closureJson).contains("\"organization_id\":", "\"cohort_id\":\"c1\"");

        LlmProblemDetailDto problem = new LlmProblemDetailDto(
                "delivery_blocked", true, "req-1", "Blocked", "Title", 409, "type", "inst");
        String problemJson = mapper.writeValueAsString(problem);
        assertThat(problemJson).contains("\"request_id\":\"req-1\"", "\"retryable\":true");
    }
}
