package ar.edu.utn.frc.tup.p4.dtos.storefront;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * DTO carrying the specific mechanical effect parameters of an offer.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OfferConfigurationDto {

    /**
     * Failed attempts absorbed before exhaustion (SHIELD).
     */
    @Schema(example = "3")
    private Integer charges;

    /**
     * Challenge scope of a shield or a boost.
     */
    @Schema(example = "PRACTICAL_ONLY")
    @JsonProperty("applicable_challenges")
    private ChallengeApplicability applicableChallenges;

    /** Whether a shield or a boost can be used in exams; {@code null} for other types. */
    @Schema(example = "true")
    @JsonProperty("usable_in_exams")
    private Boolean usableInExams;

    /**
     * Reward multiplier factor (BOOST_XP, BOOST_COINS).
     */
    @Schema(example = "2.0")
    private BigDecimal multiplier;

    /**
     * Boost duration modality (TTL or PER_EXAM).
     */
    @Schema(example = "TTL")
    @JsonProperty("boost_mode")
    private BoostMode boostMode;

    /**
     * Active duration in minutes for TTL mode.
     */
    @Schema(example = "120")
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /**
     * Covered evaluation attempts count for PER_EXAM mode.
     */
    @Schema(example = "1")
    private Integer attempts;

    /**
     * Attempt consumption rule for evaluations.
     */
    @Schema(example = "PER_EXAM_STARTED")
    @JsonProperty("consumption_rule")
    private ConsumptionRule consumptionRule;

    /**
     * Number of extra lives restored (LIFE).
     */
    @Schema(example = "5")
    @JsonProperty("lives_granted")
    private Integer livesGranted;

    /**
     * AI credits granted (AI_CREDITS).
     */
    @Schema(example = "50")
    @JsonProperty("credits_quantity")
    private Integer creditsQuantity;

    /**
     * AI credit packages available from LLM capacity pool (AI_CREDITS).
     */
    @Schema(example = "20")
    @JsonProperty("packages_available")
    private Integer packagesAvailable;

    /**
     * Human-readable summary of the mechanical effect.
     */
    @Schema(example = "Multiplica XP x2.0 (Por 2 horas)")
    @JsonProperty("effect_summary")
    private String effectSummary;
}
