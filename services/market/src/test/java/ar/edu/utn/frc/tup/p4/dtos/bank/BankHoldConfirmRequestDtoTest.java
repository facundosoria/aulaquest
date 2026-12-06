package ar.edu.utn.frc.tup.p4.dtos.bank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldConfirmRequestDto} (US-138 T07, design D3;
 * order-confirmation "Confirm command carries only correlationId and holdId").
 */
class BankHoldConfirmRequestDtoTest {

    @Test
    @DisplayName("Given correlationId and holdId, when the record is constructed, then its accessors round-trip both")
    void roundTripsCorrelationIdAndHoldId() {
        BankHoldConfirmRequestDto request = new BankHoldConfirmRequestDto("evt-1234", "hld-mock-42");

        assertThat(request.correlationId()).isEqualTo("evt-1234");
        assertThat(request.holdId()).isEqualTo("hld-mock-42");
    }

    @Test
    @DisplayName("The default confirm keeps its two-field wire contract despite the optional auction settlement")
    void defaultConfirm_should_keepTheLegacyWireContract() {
        JsonNode wire = new ObjectMapper().valueToTree(new BankHoldConfirmRequestDto("evt-1234", "hld-mock-42"));

        assertThat(wire.size()).isEqualTo(2);
        assertThat(wire.path("correlation_id").asText()).isEqualTo("evt-1234");
        assertThat(wire.path("hold_id").asText()).isEqualTo("hld-mock-42");
        assertThat(wire.has("settlement")).isFalse();
    }
}
