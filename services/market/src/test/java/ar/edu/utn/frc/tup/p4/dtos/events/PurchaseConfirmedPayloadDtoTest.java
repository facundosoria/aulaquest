package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link PurchaseConfirmedPayloadDto} (US-138 T05; contract
 * shape since US-1051 T02): the application {@code ObjectMapper} writes the
 * contract JSON, with ISO-8601 {@code confirmedAt} and without the internal
 * order id.
 */
class PurchaseConfirmedPayloadDtoTest {

    @Test
    @DisplayName("Given a confirmed purchase, when serialized with the application ObjectMapper, "
            + "then it is the contract JSON without aggregateOrderId")
    void serializesAsContractJson() throws Exception {
        PurchaseConfirmedPayloadDto payload = new PurchaseConfirmedPayloadDto(
                "6f1c2e8a-9b3d-4a57-8e21-0c4d5f6a7b8c", "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "COURSE_PROG4_2026", "7", "Escudo anti-error", ItemType.SHIELD, 1, 120,
                "4d2b7a90-1c3e-4f5a-8b6d-0e9f1a2b3c4d", Instant.parse("2026-10-04T15:30:00Z"), 42L);

        String json = new MappersConfig().objectMapper().writeValueAsString(payload);

        assertThat(json).isEqualTo("{\"order_id\":\"6f1c2e8a-9b3d-4a57-8e21-0c4d5f6a7b8c\","
                + "\"student_id\":\"3fa85f64-5717-4562-b3fc-2c963f66afa6\",\"course_id\":\"COURSE_PROG4_2026\","
                + "\"offer_id\":\"7\",\"offer_name\":\"Escudo anti-error\",\"item_type\":\"SHIELD\","
                + "\"quantity\":1,\"amount\":120,\"hold_id\":\"4d2b7a90-1c3e-4f5a-8b6d-0e9f1a2b3c4d\","
                + "\"confirmed_at\":\"2026-10-04T15:30:00Z\"}");
        assertThat(payload.aggregateOrderId()).isEqualTo(42L);
    }
}
