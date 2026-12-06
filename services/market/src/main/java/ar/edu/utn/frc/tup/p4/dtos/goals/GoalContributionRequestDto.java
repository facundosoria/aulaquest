package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.validation.WholeCoins;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * Request payload for a student's contribution to a collective goal
 * (US-9473). The idempotency key travels in the body, like the purchase.
 *
 * @param amount whole coins the student asks to contribute, before trimming
 *        (D13); coins have no decimals, so a fraction is rejected
 * @param idempotencyKey client-generated idempotency key (at most 100 chars)
 */
@Builder
@Schema(description = "Solicitud de aporte de un alumno a una meta colectiva")
public record GoalContributionRequestDto(
        @NotNull
        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El aporte debe ser un número entero de monedas")
        @JsonProperty("amount")
        @Schema(description = "Monedas enteras que el alumno pide aportar, antes del recorte", example = "200",
                requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal amount,

        @NotBlank
        @Size(max = GoalContributionRequestEntity.CORRELATION_ID_LENGTH)
        @JsonProperty("idempotency_key")
        @Schema(description = "Clave de idempotencia generada por el cliente",
                example = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d", requiredMode = Schema.RequiredMode.REQUIRED)
        String idempotencyKey) {

    /**
     * Integer digits allowed in {@code amount}: the goal amount columns'
     * precision minus their scale.
     */
    public static final int AMOUNT_INTEGER_DIGITS = GoalEntity.PRICE_PRECISION - GoalEntity.PRICE_SCALE;
}
