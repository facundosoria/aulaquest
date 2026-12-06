package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalContributionResponseDto: accepted contribution serialization")
class GoalContributionResponseDtoTest {

    private final ObjectMapper mapper = RestWire.requestMapper();

    @Test
    @DisplayName("Serializes exactly the seven snake_case fields with the status name")
    void serializesSnakeCaseFields() throws Exception {
        GoalContributionResponseDto dto = GoalContributionResponseDto.builder()
                .contributionId(42L)
                .requestedAmount(new BigDecimal("500.00"))
                .effectiveAmount(new BigDecimal("200.00"))
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .myTotalAmount(new BigDecimal("300.00"))
                .goalConfirmedAmount(new BigDecimal("800.00"))
                .goalTargetAmount(new BigDecimal("1000.00"))
                .build();

        JsonNode json = mapper.readTree(mapper.writeValueAsString(dto));

        assertThat(json.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "contribution_id", "requested_amount", "effective_amount", "status",
                "my_total_amount", "goal_confirmed_amount", "goal_target_amount");
        assertThat(json.get("contribution_id").asLong()).isEqualTo(42L);
        assertThat(json.get("requested_amount").decimalValue()).isEqualByComparingTo("500");
        assertThat(json.get("effective_amount").decimalValue()).isEqualByComparingTo("200");
        assertThat(json.get("status").asText()).isEqualTo("HOLD_REQUESTED");
        assertThat(json.get("my_total_amount").decimalValue()).isEqualByComparingTo("300");
        assertThat(json.get("goal_confirmed_amount").decimalValue()).isEqualByComparingTo("800");
        assertThat(json.get("goal_target_amount").decimalValue()).isEqualByComparingTo("1000");
    }
}
