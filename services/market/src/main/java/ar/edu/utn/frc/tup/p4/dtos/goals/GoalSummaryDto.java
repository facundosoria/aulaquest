package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One collective goal in the course goal listing, identical for students and
 * professors (US-9478). Progress is always computed over the confirmed amount.
 *
 * @param goalId unique goal identifier
 * @param title display title of the goal
 * @param status current lifecycle status of the goal
 * @param benefitType benefit category (ITEM or EXTERNAL)
 * @param rewardItem snapshot of the selected reward item
 * @param externalBenefit details of an external benefit
 * @param contributionMode contribution modality (FREE or FIXED)
 * @param targetAmount target coin amount required to fund the goal
 * @param confirmedAmount coins confirmed in Accounting holds
 * @param progressPercent integer progress from 0 to 100 over the confirmed amount
 * @param contributorsCount number of students who contributed
 * @param closesAt closing deadline timestamp
 * @param remainingSeconds seconds left until the deadline, 0 when not OPEN or already past
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Resumen de una meta colectiva en el listado del curso")
public record GoalSummaryDto(
        @JsonProperty("goal_id")
        @Schema(description = "Identificador único de la meta colectiva", example = "1")
        Long goalId,

        @JsonProperty("title")
        @Schema(description = "Título de la meta colectiva", example = "Comprar proyector para el aula magna")
        String title,

        @JsonProperty("status")
        @Schema(description = "Estado actual del ciclo de vida de la meta", example = "OPEN")
        GoalStatus status,

        @JsonProperty("benefit_type")
        @Schema(description = "Tipo de beneficio al completar la meta (ITEM o EXTERNAL)", example = "ITEM")
        GoalBenefitType benefitType,

        @JsonProperty("reward_item")
        @Schema(description = "Detalle del ítem de recompensa si benefit_type es ITEM")
        GoalRewardItemDto rewardItem,

        @JsonProperty("external_benefit")
        @Schema(description = "Detalle del beneficio externo si benefit_type es EXTERNAL")
        GoalExternalBenefitDto externalBenefit,

        @JsonProperty("contribution_mode")
        @Schema(description = "Modalidad de aporte: libre (FREE) o cuota fija (FIXED)", example = "FREE")
        GoalContributionMode contributionMode,

        @JsonProperty("target_amount")
        @Schema(description = "Monto objetivo en monedas a recaudar", example = "1000.00")
        BigDecimal targetAmount,

        @JsonProperty("confirmed_amount")
        @Schema(description = "Monto total confirmado en holds activos de Accounting", example = "300.00")
        BigDecimal confirmedAmount,

        @JsonProperty("progress_percent")
        @Schema(description = "Progreso entero de 0 a 100 calculado sobre el monto confirmado", example = "30")
        Integer progressPercent,

        @JsonProperty("contributors_count")
        @Schema(description = "Cantidad de estudiantes que aportaron a la meta", example = "5")
        Integer contributorsCount,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("closes_at")
        @Schema(description = "Fecha y hora límite de cierre de la meta", example = "2026-12-01T23:59:59")
        LocalDateTime closesAt,

        @JsonProperty("remaining_seconds")
        @Schema(description = "Segundos hasta el cierre; 0 si la meta no está OPEN o ya venció", example = "3600")
        Long remainingSeconds
) {
}
