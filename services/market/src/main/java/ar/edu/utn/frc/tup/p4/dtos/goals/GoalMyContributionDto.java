package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * The calling student's own contribution to a goal (US-9478). It is always
 * present in the student detail; without a contribution the amounts are zero
 * and the status is {@code null}.
 *
 * @param confirmedAmount coins of the student already confirmed
 * @param pendingAmount coins of the student still in flight
 * @param status contribution status, {@code null} when the student has not contributed
 * @param remainingAllowance coins the student can still contribute, 0 when the goal is not OPEN
 * @param lastRejectedIncrease last top-up Accounting rejected, {@code null} when none or a newer one was requested;
 *                             kept after the contribution is charged or released
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Aporte propio del alumno a la meta")
public record GoalMyContributionDto(
        @JsonProperty("confirmed_amount")
        @Schema(description = "Monedas del alumno ya confirmadas", example = "100.00")
        BigDecimal confirmedAmount,

        @JsonProperty("pending_amount")
        @Schema(description = "Monedas del alumno todavía en vuelo", example = "0.00")
        BigDecimal pendingAmount,

        @JsonProperty("status")
        @Schema(description = "Estado del aporte; null si el alumno no aportó", example = "CHARGED",
                nullable = true)
        GoalContributionStatus status,

        @JsonProperty("remaining_allowance")
        @Schema(description = "Monedas que el alumno todavía puede aportar; 0 si la meta no está OPEN",
                example = "100.00")
        BigDecimal remainingAllowance,

        @JsonProperty("last_rejected_increase")
        @Schema(description = "Último aumento del aporte que Accounting rechazó (p. ej. saldo insuficiente); "
                + "null si no hubo ninguno o si se pidió uno nuevo después; se conserva aunque el aporte "
                + "ya esté cobrado o liberado", nullable = true)
        GoalRejectedIncreaseDto lastRejectedIncrease
) {
}
