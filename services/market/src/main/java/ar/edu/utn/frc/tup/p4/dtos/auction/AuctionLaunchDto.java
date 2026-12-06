package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Body of a direct auction launch (US-5347, Taiga #5350). The embedded lot
 * selects a template and optional overrides, while the remaining fields
 * define bidding rules. Semantic validation follows authorization.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "AuctionLaunchDto", description = "Direct template-based auction launch")
public class AuctionLaunchDto {

    /** Schema default of the optional flags. */
    private static final String DEFAULT_FALSE = "false";

    /** One hour: the shortest accepted duration. */
    public static final int MIN_DURATION_MINUTES = 60;

    /** Fourteen days: the longest accepted duration. */
    public static final int MAX_DURATION_MINUTES = 14 * 24 * 60;

    /** Maximum auction lot name length inherited from the template contract. */
    private static final int MAX_LOT_NAME_LENGTH = 150;

    /** Maximum auction lot description length inherited from the template contract. */
    private static final int MAX_LOT_DESCRIPTION_LENGTH = 500;

    /** Direct unit lot input, resolved only after authorization. */
    @NotNull(message = "El lote es obligatorio.")
    @Schema(description = "Direct template-based unit lot", requiredMode = Schema.RequiredMode.REQUIRED,
            implementation = AuctionLaunchLotSchema.class)
    private JsonNode lot;

    /** Bidding mode: visible or blind. Mandatory. */
    @NotNull(message = "La modalidad de la puja es obligatoria.")
    @Schema(description = "Modalidad de la puja", example = "VISIBLE",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private AuctionMode mode;

    /** Auction duration in minutes, from one hour to fourteen days. Mandatory. */
    @NotNull(message = "La duración es obligatoria.")
    @Min(value = MIN_DURATION_MINUTES, message = "La duración debe ser de al menos 60 minutos (1 hora).")
    @Max(value = MAX_DURATION_MINUTES, message = "La duración no puede superar los 20160 minutos (14 días).")
    @JsonProperty("duration_minutes")
    @Schema(description = "Duración de la subasta en minutos", example = "4320",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer durationMinutes;

    /** Length of the final phase in minutes. Only informed in a visible auction. */
    @JsonProperty("final_phase_minutes")
    @Schema(description = "Duración de la fase final en minutos; solo en la puja visible", example = "30")
    private Integer finalPhaseMinutes;

    /** Minimum raise per bid, in coins. Only informed in a visible auction. */
    @JsonProperty("min_increment")
    @Schema(description = "Incremento mínimo de cada puja, en monedas; solo en la puja visible", example = "5")
    private BigDecimal minIncrement;

    /** Opening price of the auction, in coins. */
    @PositiveOrZero(message = "La base no puede ser negativa.")
    @JsonProperty("base_amount")
    @Schema(description = "Importe base de la subasta, en monedas", example = "120")
    private BigDecimal baseAmount;

    /** Whether the losing bids pay their full hold (DEC-048); absent means false. */
    @JsonProperty("losing_bids_pay")
    @Schema(description = "Si es true, cada oferta perdedora paga su última oferta completa al cerrar la "
            + "subasta y no se puede retirar; si no viene, es false", example = "false", defaultValue = "false")
    private Boolean losingBidsPay;

    /** Whether a student who withdrew a bid may bid again; absent means false. */
    @JsonProperty("allow_rebid_after_withdrawal")
    @Schema(description = "Si es true, un alumno que retiró su oferta puede volver a ofertar en la subasta; "
            + "solo aplica en la puja ciega cuando las ofertas perdedoras no pagan; si no viene, es false",
            example = DEFAULT_FALSE, defaultValue = DEFAULT_FALSE)
    private Boolean allowRebidAfterWithdrawal;

    /**
     * Legacy copy of the source offer: the lot decides
     * ({@code lot.source_offer_id}); a value here must equal it (#450).
     */
    @JsonProperty("source_offer_id")
    @Schema(description = "Copia heredada de lot.source_offer_id: el origen lo decide el lote. Si viene con valor "
            + "tiene que coincidir con lot.source_offer_id; si no, responde 400. Solo un borrador puede cambiar "
            + "el origen del lote", example = "42")
    private Long sourceOfferId;

    /**
     * Resolves the optional flag, so an absent or null value means false.
     *
     * @return true only when the request enables it
     */
    @JsonIgnore
    @Schema(hidden = true)
    public boolean losingBidsPayOrDefault() {
        return Boolean.TRUE.equals(losingBidsPay);
    }

    /**
     * Resolves the optional re-bid flag, so an absent or null value means false.
     *
     * @return true only when the request enables it
     */
    @JsonIgnore
    @Schema(hidden = true)
    public boolean allowRebidAfterWithdrawalOrDefault() {
        return Boolean.TRUE.equals(allowRebidAfterWithdrawal);
    }

    /**
     * Tells whether the re-bid flag fits the auction: a withdrawn student can
     * bid again only in a blind auction whose losing bids do not pay, the only
     * kind where a bid can be withdrawn.
     *
     * @return true when the flag is off, the mode is not known yet, or the rule holds
     */
    @JsonIgnore
    @AssertTrue(message = "Volver a ofertar tras un retiro solo aplica en la puja ciega "
            + "y cuando las ofertas perdedoras no pagan.")
    @Schema(hidden = true)
    public boolean isRebidAfterWithdrawalValid() {
        if (!allowRebidAfterWithdrawalOrDefault() || mode == null) {
            return true;
        }
        return mode == AuctionMode.BLIND && !losingBidsPayOrDefault();
    }

    /**
     * Tells whether the final phase matches the mode and the duration: informed,
     * positive and shorter than the auction only in a visible auction, and
     * absent in a blind one.
     *
     * @return true when the rule holds or cannot be judged yet
     */
    @JsonIgnore
    @AssertTrue(message = "La fase final es obligatoria en la puja visible, mayor que 0 y menor que la duración; "
            + "en la puja ciega no se informa.")
    @Schema(hidden = true)
    public boolean isFinalPhaseValid() {
        if (mode == null) {
            return true;
        }
        if (mode == AuctionMode.BLIND) {
            return finalPhaseMinutes == null;
        }
        if (finalPhaseMinutes == null || finalPhaseMinutes <= 0) {
            return false;
        }
        return durationMinutes == null || finalPhaseMinutes < durationMinutes;
    }

    /**
     * Tells whether the minimum increment matches the mode and its own sign:
     * positive and even absent in a visible auction, and absent in a blind one.
     *
     * @return true when the rule holds or cannot be judged yet
     */
    @JsonIgnore
    @AssertTrue(message = "El incremento mínimo solo aplica en la puja visible y, si viene, debe ser mayor que 0.")
    @Schema(hidden = true)
    public boolean isMinIncrementValid() {
        if (mode == null || minIncrement == null) {
            return true;
        }
        return mode != AuctionMode.BLIND && minIncrement.signum() > 0;
    }

    /** Strict OpenAPI shape for the direct lot parsed after authorization. */
    @Getter
    @Setter
    @Schema(name = "AuctionLaunchLot", description = "Template selector and strict configuration override",
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public static class AuctionLaunchLotSchema {

        /** Active base-template identifier. */
        @NotNull
        @JsonProperty("template_id")
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "shield")
        private String templateId;

        /** Source course catalog offer identifier. */
        @JsonProperty("source_offer_id")
        @Schema(example = "42")
        private Long sourceOfferId;

        /** Optional auction-only display name override. */
        @Schema(maxLength = MAX_LOT_NAME_LENGTH, example = "Exam shield")
        private String name;

        /** Optional auction-only description override. */
        @Schema(maxLength = MAX_LOT_DESCRIPTION_LENGTH)
        private String description;

        /** Optional icon shape for a template lot; ignored when the lot copies an offer. */
        @JsonProperty("icon_shape")
        @Schema(minimum = "1", example = "1")
        private Integer iconShape;

        /** Optional icon colour for a template lot; ignored when the lot copies an offer. */
        @JsonProperty("icon_variant")
        @Schema(example = "default",
                allowableValues = {"default", "azure", "amethyst", "amber", "emerald", "crimson"})
        private String iconVariant;

        /** Strict override selected by the template item type and boost mode. */
        @Schema(anyOf = {ShieldConfigurationSchema.class, BoostTtlConfigurationSchema.class,
                BoostPerExamConfigurationSchema.class})
        private JsonNode configuration;
    }

    /** Configuration override accepted for SHIELD templates. */
    @Getter
    @Setter
    @Schema(name = "AuctionLaunchShieldConfiguration",
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public static class ShieldConfigurationSchema {

        /** Positive number of uses. */
        @Schema(minimum = "1", example = "2")
        private Integer charges;

        /** Challenges protected by the shield. */
        @JsonProperty("applicable_challenges")
        private ChallengeApplicability applicableChallenges;

        /** Whether the shield can be used in exams. */
        @JsonProperty("usable_in_exams")
        private Boolean usableInExams;
    }

    /** Configuration override accepted for a TTL BOOST_XP template. */
    @Getter
    @Setter
    @Schema(name = "AuctionLaunchBoostTtlConfiguration",
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public static class BoostTtlConfigurationSchema {

        /** Boost factor. */
        @Schema(minimum = "1.10", example = "1.50")
        private BigDecimal multiplier;

        /** Selects time-to-live delivery. */
        @JsonProperty("boost_mode")
        @Schema(allowableValues = "TTL", example = "TTL")
        private String boostMode;

        /** Positive duration of the boost. */
        @JsonProperty("duration_minutes")
        @Schema(minimum = "1", example = "120")
        private Integer durationMinutes;
    }

    /** Configuration override accepted for a per-exam BOOST_XP template. */
    @Getter
    @Setter
    @Schema(name = "AuctionLaunchBoostPerExamConfiguration",
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public static class BoostPerExamConfigurationSchema {

        /** Boost factor. */
        @Schema(minimum = "1.10", example = "1.50")
        private BigDecimal multiplier;

        /** Selects per-exam delivery. */
        @JsonProperty("boost_mode")
        @Schema(allowableValues = "PER_EXAM", example = "PER_EXAM")
        private String boostMode;

        /** Positive number of exam attempts. */
        @Schema(minimum = "1", example = "3")
        private Integer attempts;

        /** Attempt consumption policy. */
        @JsonProperty("consumption_rule")
        private ConsumptionRule consumptionRule;
    }
}
