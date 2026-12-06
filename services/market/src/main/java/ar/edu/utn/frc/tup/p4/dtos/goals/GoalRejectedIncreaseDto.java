package ar.edu.utn.frc.tup.p4.dtos.goals;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The last increase of a contribution that Accounting rejected (issue #376), shown inside the student's own
 * contribution so a failed top-up is not mistaken for a pending one.
 *
 * @param amount coins of the rejected increase, not part of the confirmed total
 * @param reason Accounting's rejection code, {@code null} when it sent none
 * @param rejectedAt when the rejection was applied
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Último aumento del aporte rechazado por Accounting")
public record GoalRejectedIncreaseDto(
        @JsonProperty("amount")
        @Schema(description = "Monedas del aumento rechazado; no integran el total confirmado", example = "50.00")
        BigDecimal amount,

        @JsonProperty("reason")
        @Schema(description = "Código de rechazo de Accounting; null si no informó motivo", example = "INSUFFICIENT_BALANCE",
                nullable = true)
        String reason,

        @JsonProperty("rejected_at")
        @Schema(description = "Momento en que se registró el rechazo", example = "2026-03-04T10:30:00")
        LocalDateTime rejectedAt
) {
}
