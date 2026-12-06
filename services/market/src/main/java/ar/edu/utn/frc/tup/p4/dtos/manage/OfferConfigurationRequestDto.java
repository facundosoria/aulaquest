package ar.edu.utn.frc.tup.p4.dtos.manage;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;

/**
 * Nested effect-configuration input for a publish/edit request. Per-item-type
 * completeness is validated by {@code ValidOfferConfiguration}, not here.
 * Carries no {@code effectSummary}: that field is server-computed output only.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OfferConfigurationRequestDto {

    /**
     * Failed attempts absorbed before exhaustion (SHIELD).
     */
    @Positive
    @Max(CatalogOfferLimits.MAX_CHARGES)
    private Integer charges;

    /**
     * Challenge scope: required for shields; optional for boosts, which
     * default to {@code ALL}.
     */
    @JsonProperty("applicable_challenges")
    private ChallengeApplicability applicableChallenges;

    /**
     * Whether the item may also be used in exams: required for shields;
     * boosts default to true.
     */
    @JsonProperty("usable_in_exams")
    private Boolean usableInExams;

    /**
     * Reward multiplier factor (BOOST_XP, BOOST_COINS).
     */
    @DecimalMin("1.10")
    @DecimalMax(CatalogOfferLimits.MAX_MULTIPLIER)
    @Digits(integer = 2, fraction = 2)
    private BigDecimal multiplier;

    /**
     * Boost duration modality (TTL or PER_EXAM).
     */
    @JsonProperty("boost_mode")
    private BoostMode boostMode;

    /**
     * Active duration in minutes for TTL mode.
     */
    @Positive
    @Max(CatalogOfferLimits.MAX_BOOST_DURATION_MINUTES)
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /**
     * Covered evaluation attempts count for PER_EXAM mode.
     */
    @Positive
    @Max(CatalogOfferLimits.MAX_ATTEMPTS)
    private Integer attempts;

    /**
     * Attempt consumption rule for evaluations.
     */
    @JsonProperty("consumption_rule")
    private ConsumptionRule consumptionRule;

    /**
     * Number of extra lives restored (LIFE).
     */
    @Positive
    @Max(CatalogOfferLimits.MAX_LIVES_GRANTED)
    @JsonProperty("lives_granted")
    private Integer livesGranted;

    /**
     * AI credits granted (AI_CREDITS). Must be a positive multiple of 10.
     */
    @Positive
    @Max(value = CourseCatalogOfferEntity.MAX_CREDITS_QUANTITY,
            message = "La cantidad de créditos no puede superar los {value}.")
    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    @JsonProperty("credits_quantity")
    private Integer creditsQuantity;
}
