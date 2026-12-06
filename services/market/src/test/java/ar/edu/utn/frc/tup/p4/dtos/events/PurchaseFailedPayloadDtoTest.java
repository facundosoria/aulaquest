package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.PurchaseFailureReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link PurchaseFailedPayloadDto} (US-1051 T02): the
 * application {@code ObjectMapper} writes the contract JSON, with ISO-8601
 * {@code failedAt}, no price and without the internal order id.
 */
class PurchaseFailedPayloadDtoTest {

    @Test
    @DisplayName("Given a failed purchase, when serialized with the application ObjectMapper, "
            + "then it is the contract JSON without aggregateOrderId")
    void serializesAsContractJson() throws Exception {
        PurchaseFailedPayloadDto payload = new PurchaseFailedPayloadDto(
                "a3e5c7d9-1b2f-4c6e-9a8b-7d6c5e4f3a21", "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "COURSE_PROG4_2026", "7", "Escudo anti-error", ItemType.SHIELD, 1,
                PurchaseFailureReason.INSUFFICIENT_FUNDS, Instant.parse("2026-10-04T15:30:05Z"), 42L);

        String json = new MappersConfig().objectMapper().writeValueAsString(payload);

        assertThat(json).isEqualTo("{\"order_id\":\"a3e5c7d9-1b2f-4c6e-9a8b-7d6c5e4f3a21\","
                + "\"student_id\":\"3fa85f64-5717-4562-b3fc-2c963f66afa6\",\"course_id\":\"COURSE_PROG4_2026\","
                + "\"offer_id\":\"7\",\"offer_name\":\"Escudo anti-error\",\"item_type\":\"SHIELD\","
                + "\"quantity\":1,\"reason\":\"INSUFFICIENT_FUNDS\",\"failed_at\":\"2026-10-04T15:30:05Z\"}");
        assertThat(payload.aggregateOrderId()).isEqualTo(42L);
    }
}
