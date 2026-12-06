package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Collective goal details in professor management view (D16, US-9465).
 *
 * @param goalId unique goal identifier
 * @param title display title of the goal
 * @param description detailed description of the goal
 * @param benefitType benefit category (ITEM or EXTERNAL)
 * @param rewardItem reward item copy details if benefitType is ITEM
 * @param externalBenefit external benefit details if benefitType is EXTERNAL
 * @param targetAmount target coin amount required to fulfill the goal
 * @param contributionMode contribution modality (FREE or FIXED)
 * @param minContribution minimum first contribution in FREE mode
 * @param maxPerStudent maximum cumulative contribution per student in FREE mode
 * @param fixedAmount fixed contribution quota per student in FIXED mode
 * @param closesAt closing deadline timestamp
 * @param pendingClosesAt requested closing deadline extension pending confirmation
 * @param onFailure policy applied to pledged coins upon failure (REFUND)
 * @param status current lifecycle status of the goal (DRAFT, OPEN, etc.)
 * @param committedAmount total coins currently committed
 * @param confirmedAmount total coins confirmed in active Accounting holds
 * @param contributorsCount number of students who made contributions
 * @param publishedAt timestamp when the goal was published to OPEN status
 * @param hasContributions indicates whether goal has student contributions
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Detalle completo de una meta colectiva en la vista de gestión del profesor")
public record GoalResponseDto(
        @JsonProperty("goal_id")
        @Schema(description = "Identificador único de la meta colectiva", example = "1")
        Long goalId,

        @JsonProperty("title")
        @Schema(description = "Título de la meta colectiva", example = "Comprar proyector para el aula magna")
        String title,

        @JsonProperty("description")
        @Schema(description = "Descripción detallada del objetivo de la meta",
                example = "Meta comunitaria para equipar el aula con un nuevo proyector")
        String description,

        @JsonProperty("benefit_type")
        @Schema(description = "Tipo de beneficio al completar la meta (ITEM o EXTERNAL)", example = "ITEM")
        GoalBenefitType benefitType,

        @JsonProperty("reward_item")
        @Schema(description = "Detalle del ítem de recompensa si benefit_type es ITEM")
        GoalRewardItemDto rewardItem,

        @JsonProperty("external_benefit")
        @Schema(description = "Detalle del beneficio externo si benefit_type es EXTERNAL")
        GoalExternalBenefitDto externalBenefit,

        @JsonProperty("target_amount")
        @Schema(description = "Monto objetivo en monedas a recaudar", example = "1000.00")
        BigDecimal targetAmount,

        @JsonProperty("contribution_mode")
        @Schema(description = "Modalidad de aporte: libre (FREE) o cuota fija (FIXED)", example = "FREE")
        GoalContributionMode contributionMode,

        @JsonProperty("min_contribution")
        @Schema(description = "Monto mínimo por aporte en modalidad FREE", example = "50.00")
        BigDecimal minContribution,

        @JsonProperty("max_per_student")
        @Schema(description = "Tope máximo acumulado por estudiante en modalidad FREE", example = "200.00")
        BigDecimal maxPerStudent,

        @JsonProperty("fixed_amount")
        @Schema(description = "Monto de cuota fija por estudiante en modalidad FIXED", example = "100.00")
        BigDecimal fixedAmount,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("closes_at")
        @Schema(description = "Fecha y hora límite de cierre de la meta", example = "2026-12-01T23:59:59")
        LocalDateTime closesAt,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("pending_closes_at")
        @Schema(description = "Fecha y hora límite de cierre solicitada y pendiente de confirmación de holds",
                example = "2026-12-15T23:59:59")
        LocalDateTime pendingClosesAt,

        @JsonProperty("on_failure")
        @Schema(description = "Política ante fallo de la meta (REFUND o FORFEIT)", example = "REFUND")
        GoalFailurePolicy onFailure,

        @JsonProperty("status")
        @Schema(description = "Estado actual del ciclo de vida de la meta", example = "OPEN")
        GoalStatus status,

        @JsonProperty("committed_amount")
        @Schema(description = "Monto total comprometido en monedas (confirmado + aportes en vuelo)", example = "350.00")
        BigDecimal committedAmount,

        @JsonProperty("confirmed_amount")
        @Schema(description = "Monto total confirmado en holds activos de Accounting", example = "300.00")
        BigDecimal confirmedAmount,

        @JsonProperty("contributors_count")
        @Schema(description = "Cantidad de estudiantes que aportaron a la meta", example = "5")
        Integer contributorsCount,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("published_at")
        @Schema(description = "Fecha y hora de publicación de la meta", example = "2026-10-16T12:00:00")
        LocalDateTime publishedAt,

        @JsonProperty("has_contributions")
        @Schema(description = "Indica si la meta tiene aportes registrados (committed_amount > 0)", example = "true")
        Boolean hasContributions
) {

    /**
     * Compact constructor computing {@code hasContributions} if null.
     */
    public GoalResponseDto {
        if (hasContributions == null) {
            hasContributions = committedAmount != null && committedAmount.compareTo(BigDecimal.ZERO) > 0;
        }
    }
}
