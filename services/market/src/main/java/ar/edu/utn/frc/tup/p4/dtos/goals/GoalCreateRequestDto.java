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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Request payload for creating a collective goal in a course cohort (D2, D22).
 *
 * <p>Can be created in {@code DRAFT} or published immediately to {@code OPEN}.
 * Defaults: failure policy is {@code REFUND} and publication is false.</p>
 *
 * @param title display title of the goal (1 to 150 characters)
 * @param description optional description of the goal (at most 500 chars)
 * @param benefitType benefit category: inventory item or external benefit
 * @param rewardItem reward item specification when benefitType is ITEM
 * @param externalBenefit external benefit details when benefitType is EXTERNAL
 * @param targetAmount total coin target for the goal (greater than zero)
 * @param contributionMode contribution modality: FREE or FIXED (D3)
 * @param minContribution minimum coins for first contribution in FREE mode
 * @param maxPerStudent maximum cumulative coins per student in FREE mode
 * @param fixedAmount fixed coin quota per student in FIXED mode (D3, D8)
 * @param closesAt future deadline timestamp when the goal closes (D9, D23)
 * @param onFailure policy applied to pledged coins upon failure (REFUND)
 * @param publish whether to publish immediately upon creation (default false)
 */
@Builder
@Schema(description = "Solicitud de creación de una meta colectiva para un curso")
public record GoalCreateRequestDto(
        @NotBlank
        @Size(min = 1, max = GoalEntity.TITLE_LENGTH)
        @JsonProperty("title")
        @Schema(description = "Título de la meta colectiva", example = "Comprar proyector para el aula magna")
        String title,

        @Size(max = GoalEntity.DESCRIPTION_LENGTH)
        @JsonProperty("description")
        @Schema(description = "Descripción detallada del objetivo de la meta colectiva",
                example = "Meta comunitaria para equipar el aula con un nuevo proyector")
        String description,

        @NotNull
        @JsonProperty("benefit_type")
        @Schema(description = "Tipo de beneficio al completar la meta (ITEM o EXTERNAL)", example = "ITEM")
        GoalBenefitType benefitType,

        @Valid
        @JsonProperty("reward_item")
        @Schema(description = "Configuración del ítem de recompensa si benefit_type es ITEM")
        GoalRewardItemDto rewardItem,

        @Valid
        @JsonProperty("external_benefit")
        @Schema(description = "Configuración del beneficio externo si benefit_type es EXTERNAL")
        GoalExternalBenefitDto externalBenefit,

        @NotNull
        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto objetivo debe ser un número entero de monedas")
        @JsonProperty("target_amount")
        @Schema(description = "Monto objetivo total en monedas para cumplir la meta", example = "1000.00")
        BigDecimal targetAmount,

        @NotNull
        @JsonProperty("contribution_mode")
        @Schema(description = "Modalidad de aporte: libre (FREE) o cuota fija (FIXED)", example = "FREE")
        GoalContributionMode contributionMode,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto mínimo de aporte debe ser un número entero de monedas")
        @JsonProperty("min_contribution")
        @Schema(description = "Monto mínimo por aporte en modalidad FREE", example = "50.00")
        BigDecimal minContribution,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El tope máximo por estudiante debe ser un número entero de monedas")
        @JsonProperty("max_per_student")
        @Schema(description = "Tope máximo acumulado por estudiante en modalidad FREE", example = "200.00")
        BigDecimal maxPerStudent,

        @Positive
        @WholeCoins(integer = AMOUNT_INTEGER_DIGITS,
                message = "El monto de cuota fija debe ser un número entero de monedas")
        @JsonProperty("fixed_amount")
        @Schema(description = "Monto de cuota fija por estudiante en modalidad FIXED", example = "100.00")
        BigDecimal fixedAmount,

        @NotNull
        @Future
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("closes_at")
        @Schema(description = "Fecha y hora límite de cierre de la meta", example = "2026-12-01T23:59:59")
        LocalDateTime closesAt,

        @JsonProperty("on_failure")
        @Schema(description = "Política aplicada a las monedas si la meta no se cumple (REFUND o FORFEIT)",
                example = "REFUND", defaultValue = "REFUND")
        GoalFailurePolicy onFailure,

        @JsonProperty("publish")
        @Schema(description = "Indica si la meta debe publicarse directamente al crearse (OPEN) o quedar en borrador (DRAFT)",
                example = "false", defaultValue = "false")
        Boolean publish
) {

    /**
     * Integer digits allowed in coin amounts: precision minus scale.
     */
    public static final int AMOUNT_INTEGER_DIGITS = GoalEntity.PRICE_PRECISION - GoalEntity.PRICE_SCALE;

    /**
     * Compact constructor applying default failure policy and publication.
     */
    public GoalCreateRequestDto {
        if (onFailure == null) {
            onFailure = GoalFailurePolicy.REFUND;
        }
        if (publish == null) {
            publish = Boolean.FALSE;
        }
    }
}
