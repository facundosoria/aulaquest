package ar.edu.utn.frc.tup.p4.dtos.order;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request payload for initiating a purchase order.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload para iniciar una orden de compra en el mercado")
public class PurchaseOrderRequestDto {

    /**
     * Catalog offer identifier to purchase.
     */
    @NotNull(message = "El offerId es obligatorio")
    @Positive(message = "El offerId debe ser un número positivo")
    @Schema(description = "Identificador numérico de la oferta del catálogo a comprar",
            example = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Client-supplied idempotency key. MUST NOT be generated server-side (P3):
     * a server-generated key would let two retries produce two different
     * orders, defeating the purpose of the key.
     */
    @NotBlank(message = "El idempotencyKey es obligatorio")
    @Size(max = OrderEntity.CORRELATION_ID_LENGTH,
            message = "El idempotencyKey no puede superar los " + OrderEntity.CORRELATION_ID_LENGTH + " caracteres")
    @Schema(description = "Clave de idempotencia única para evitar compras duplicadas", example = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d",
            requiredMode = Schema.RequiredMode.REQUIRED)
    @JsonProperty("idempotency_key")
    private String idempotencyKey;
}
