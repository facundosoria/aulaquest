package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.validation.WholeCoins;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Request payload for partially updating a collective goal (PATCH).
 *
 * <p>All fields are optional. Non-null fields represent requested updates,
 * subject to lifecycle state rules and student protection (D12).</p>
 *
 * @param title optional updated title of the goal (1 to 150 characters)
 * @param description optional updated description (up to 500 characters)
 * @param benefitType optional updated benefit type (editable only in DRAFT)
 * @param rewardItem optional updated reward item configuration
 * @param externalBenefit optional updated external benefit details
 * @param targetAmount optional updated target amount (greater than zero)
 * @param contributionMode optional updated contribution mode
 * @param minContribution optional updated minimum contribution in FREE mode
 * @param maxPerStudent optional updated maximum per student in FREE mode
 * @param fixedAmount optional updated fixed amount in FIXED mode
 * @param closesAt optional updated closing deadline (future date)
 * @param onFailure optional updated failure policy (FORFEIT to REFUND)
 * @param publish optional publish flag when editing
 */
@Builder
@Schema(description = "Solicitud de actualización parcial (PATCH) de una meta colectiva")
public record GoalUpdateRequestDto(
        @Size(min = 1, max = GoalEntity.TITLE_LENGTH)
        @JsonProperty("title")
        @Schema(description = "Título actualizado de la meta colectiva", example = "Comprar equipamiento para laboratorio")
        String title,

        @Size(max = GoalEntity.DESCRIPTION_LENGTH)
        @JsonProperty("description")
        @Schema(description = "Descripción actualizada de la meta colectiva", example = "Descripción ampliada del objetivo")
        String description,

        @JsonProperty("benefit_type")
        @Schema(description = "Tipo de beneficio (ITEM o EXTERNAL)", example = "ITEM")
        GoalBenefitType benefitType,

        @Valid
        @JsonProperty("reward_item")
        @Schema(description = "Configuración actualizada del ítem de recompensa si benefit_type es ITEM")
        GoalRewardItemDto rewardItem,

        @Valid
        @JsonProperty("external_benefit")
        @Schema(description = "Configuración actualizada del beneficio externo si benefit_type es EXTERNAL")
        GoalExternalBenefitDto externalBenefit,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto objetivo debe ser un número entero de monedas")
        @JsonProperty("target_amount")
        @Schema(description = "Monto objetivo actualizado en monedas", example = "900.00")
        BigDecimal targetAmount,

        @JsonProperty("contribution_mode")
        @Schema(description = "Modalidad de aporte (FREE o FIXED)", example = "FREE")
        GoalContributionMode contributionMode,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto mínimo de aporte debe ser un número entero de monedas")
        @JsonProperty("min_contribution")
        @Schema(description = "Monto mínimo actualizado por aporte en modalidad FREE", example = "40.00")
        BigDecimal minContribution,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El tope máximo por estudiante debe ser un número entero de monedas")
        @JsonProperty("max_per_student")
        @Schema(description = "Tope máximo actualizado por estudiante en modalidad FREE", example = "250.00")
        BigDecimal maxPerStudent,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto de cuota fija debe ser un número entero de monedas")
        @JsonProperty("fixed_amount")
        @Schema(description = "Monto de cuota fija actualizado en modalidad FIXED", example = "100.00")
        BigDecimal fixedAmount,

        @Future
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("closes_at")
        @Schema(description = "Fecha y hora límite de cierre actualizada", example = "2026-12-15T23:59:59")
        LocalDateTime closesAt,

        @JsonProperty("on_failure")
        @Schema(description = "Política ante fallo actualizada (REFUND o FORFEIT)", example = "REFUND")
        GoalFailurePolicy onFailure,

        @JsonProperty("publish")
        @Schema(description = "Indica si se solicita publicar la meta", example = "true")
        Boolean publish
) {

    /**
     * Integer digits allowed in coin amounts: precision minus scale.
     */
    public static final int AMOUNT_INTEGER_DIGITS = GoalEntity.PRICE_PRECISION - GoalEntity.PRICE_SCALE;
}
