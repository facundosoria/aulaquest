package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Request to register a pending auction bid attempt (US-8395).
 * @param amount requested total amount
 * @param idempotencyKey client-generated key
 */
@Schema(description = "Solicitud de una oferta pendiente para una subasta")
public record AuctionBidRequestDto(
        @NotNull
        @JsonProperty("amount")
        @Schema(description = "Monto total solicitado", example = "125.00",
                requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal amount,

        @NotBlank
        @Size(max = OrderEntity.CORRELATION_ID_LENGTH)
        @JsonProperty("idempotency_key")
        @Schema(description = "Clave de idempotencia generada por el cliente", example = "bid-req-001",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String idempotencyKey) {
}
