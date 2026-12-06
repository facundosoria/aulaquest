package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Block exposing AI credits package details and delivery progress
 * in the student order view.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Detalle de créditos de IA asociados a la orden")
public class OrderAiCreditsDto {

    /**
     * Quantity of credits included in the package.
     */
    @Schema(description = "Cantidad de créditos del paquete", example = "50")
    @JsonProperty("credits_quantity")
    private Integer creditsQuantity;

    /**
     * Asynchronous delivery status towards LLM service.
     */
    @Schema(description = "Estado de entrega de los créditos", example = "DELIVERED")
    @JsonProperty("delivery_status")
    private AiCreditDeliveryStatus deliveryStatus;
}
