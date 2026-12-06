package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OrderAiCreditsDto: properties and builder")
class OrderAiCreditsDtoTest {

    @Test
    @DisplayName("Populates all fields through constructor and getters")
    void populatesAllFields() {
        OrderAiCreditsDto dto = new OrderAiCreditsDto(100, AiCreditDeliveryStatus.DELIVERED);

        assertThat(dto.getCreditsQuantity()).isEqualTo(100);
        assertThat(dto.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
    }

    @Test
    @DisplayName("Populates all fields through builder")
    void populatesThroughBuilder() {
        OrderAiCreditsDto dto = OrderAiCreditsDto.builder()
                .creditsQuantity(50)
                .deliveryStatus(AiCreditDeliveryStatus.PENDING)
                .build();

        assertThat(dto.getCreditsQuantity()).isEqualTo(50);
        assertThat(dto.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
    }
}
