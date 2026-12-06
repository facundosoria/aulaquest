package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request payload for buying a chest (US-12004 T04 / Task #12019). The chest
 * comes from the path.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload para comprar un cofre del curso")
public class ChestPurchaseRequestDto {

    /**
     * Client-supplied idempotency key, same rules as a direct purchase.
     */
    @NotBlank(message = "El idempotencyKey es obligatorio")
    @Size(max = OrderEntity.CORRELATION_ID_LENGTH,
            message = "El idempotencyKey no puede superar los " + OrderEntity.CORRELATION_ID_LENGTH + " caracteres")
    @Schema(description = "Clave de idempotencia única para evitar compras duplicadas",
            example = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d", requiredMode = Schema.RequiredMode.REQUIRED)
    @JsonProperty("idempotency_key")
    private String idempotencyKey;
}
