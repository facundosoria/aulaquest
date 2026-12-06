package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * Accepted contribution ({@code 202}) with the effective amount and the
 * goal progress (US-9473, D13, D16). It never carries other students' data.
 *
 * @param contributionId identifier of the student's contribution
 * @param requestedAmount coins the student asked to contribute
 * @param effectiveAmount coins actually committed after trimming (D13)
 * @param status contribution status after this request
 * @param myTotalAmount student's total in the goal, including this one
 * @param goalConfirmedAmount coins confirmed in the goal so far
 * @param goalTargetAmount target coin amount of the goal
 */
@Builder
@Schema(description = "Resultado de un aporte aceptado: el monto real y el estado de la meta")
public record GoalContributionResponseDto(
        @JsonProperty("contribution_id")
        @Schema(description = "Identificador del aporte del alumno", example = "42")
        Long contributionId,

        @JsonProperty("requested_amount")
        @Schema(description = "Monto que pidió aportar el alumno", example = "500.00")
        BigDecimal requestedAmount,

        @JsonProperty("effective_amount")
        @Schema(description = "Monto real comprometido después del recorte", example = "200.00")
        BigDecimal effectiveAmount,

        @JsonProperty("status")
        @Schema(description = "Estado del aporte después de la solicitud", example = "HOLD_REQUESTED")
        GoalContributionStatus status,

        @JsonProperty("my_total_amount")
        @Schema(description = "Total aportado por el alumno en la meta, contando este aporte", example = "300.00")
        BigDecimal myTotalAmount,

        @JsonProperty("goal_confirmed_amount")
        @Schema(description = "Monto confirmado de la meta hasta el momento", example = "800.00")
        BigDecimal goalConfirmedAmount,

        @JsonProperty("goal_target_amount")
        @Schema(description = "Monto objetivo de la meta", example = "1000.00")
        BigDecimal goalTargetAmount) {
}
