package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Flat auction response: launch, draft and scheduled auction. */
@Getter
@RequiredArgsConstructor
public class AuctionResponseDto {

    /** Persisted aggregate identifier. */
    private final UUID id;
    /** Owning cohort. */
    @JsonProperty("course_id")
    private final String courseId;
    /** Creator's gateway identity. */
    @JsonProperty("created_by")
    private final String createdBy;
    /** Persisted lifecycle state. */
    private final AuctionStatus status;
    /** Bidding mode. */
    private final AuctionMode mode;
    /** Actual opening time. */
    @JsonProperty("starts_at")
    private final LocalDateTime startsAt;
    /** Closing time. */
    @JsonProperty("ends_at")
    private final LocalDateTime endsAt;
    /** Visible bidding final phase. */
    @JsonProperty("final_phase_minutes")
    private final Integer finalPhaseMinutes;
    /** Visible bidding increment. */
    @JsonProperty("min_increment")
    private final BigDecimal minIncrement;
    /** Optional opening amount, unrelated to catalog price. */
    @JsonProperty("base_amount")
    private final BigDecimal baseAmount;
    /** Nullable provenance; always null for direct launch. */
    @JsonProperty("source_catalog_offer_id")
    private final Long sourceCatalogOfferId;
    /** Opening snapshot marker. */
    @JsonProperty("snapshot_frozen")
    private final boolean snapshotFrozen;
    /** Exactly one embedded item lot; absent only in a historical draft without one. */
    private final Lot lot;
    /** Requested duration in minutes; optional while a draft. */
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;
    /** Scheduled opening time; present while scheduled and kept after opening. */
    @JsonProperty("scheduled_start_at")
    private LocalDateTime scheduledStartAt;
    /** Optimistic version every edit, schedule or cancel must send back. */
    private Long version;
    /** Whether the losing bids pay their full hold (DEC-048), shown before bidding. */
    @JsonProperty("losing_bids_pay")
    private boolean losingBidsPay;
    /** Whether a student who withdrew a bid may bid again, shown before bidding. */
    @JsonProperty("allow_rebid_after_withdrawal")
    private boolean allowRebidAfterWithdrawal;

    /**
     * Copies every field of an already mapped response, for subclasses that add facts.
     * @param base mapped response
     */
    protected AuctionResponseDto(AuctionResponseDto base) {
        this(base.id, base.courseId, base.createdBy, base.status, base.mode, base.startsAt, base.endsAt,
                base.finalPhaseMinutes, base.minIncrement, base.baseAmount, base.sourceCatalogOfferId,
                base.snapshotFrozen, base.lot);
        this.durationMinutes = base.durationMinutes;
        this.scheduledStartAt = base.scheduledStartAt;
        this.version = base.version;
        this.losingBidsPay = base.losingBidsPay;
        this.allowRebidAfterWithdrawal = base.allowRebidAfterWithdrawal;
    }

    /**
     * Maps the saved aggregate without refreshing mutable template data.
     * @param auction persisted aggregate
     * @return HTTP response
     */
    public static AuctionResponseDto from(AuctionEntity auction) {
        AuctionItemSnapshot item = auction.getItemSnapshot();
        Lot resolvedLot = null;
        if (item != null) {
            ItemType itemType = item.getItemType();
            boolean carriesExamFlag = itemType == ItemType.SHIELD
                    || itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS;
            Configuration configuration = new Configuration(item.getCharges(), item.getApplicableChallenges(),
                    carriesExamFlag ? item.getUsableInExams() : null,
                    item.getMultiplier(), item.getBoostMode(), item.getDurationMinutes(),
                    item.getAttempts(),
                    item.getConsumptionRule(), item.getCreditsQuantity());
            resolvedLot = new Lot(item.getTemplateId(), item.getItemType(), item.getItemName(),
                    item.getItemDescription(), configuration, item.getIconShape(), item.getIconVariant());
        }
        AuctionResponseDto response = new AuctionResponseDto(auction.getId(), auction.getCourseId(),
                auction.getCreatedBy(), auction.getStatus(), auction.getMode(), auction.getStartsAt(),
                auction.getEndsAt(), auction.getFinalPhaseMinutes(), auction.getMinIncrement(),
                auction.getBaseAmount(), auction.getSourceOfferId(), auction.isSnapshotFrozen(), resolvedLot);
        response.durationMinutes = auction.getDurationMinutes();
        response.scheduledStartAt = auction.getScheduledStartAt();
        response.version = auction.getVersion();
        response.losingBidsPay = auction.isLosingBidsPay();
        response.allowRebidAfterWithdrawal = auction.isAllowRebidAfterWithdrawal();
        return response;
    }

    /** Final embedded unit lot. */
    @Getter
    @AllArgsConstructor
    public static class Lot {
        /** Template business identity. */
        @JsonProperty("template_id")
        private final String templateId;
        /** Server-resolved type. */
        @JsonProperty("item_type")
        private final ItemType itemType;
        /** Frozen display name. */
        private final String name;
        /** Frozen optional description. */
        private final String description;
        /** Complete, applicable delivery values. */
        private final Configuration configuration;
        /** Frozen icon shape (DEC-046), derived for a template lot. */
        @JsonProperty("icon_shape")
        private final Integer iconShape;
        /** Frozen icon colour variant, with the shape. */
        @JsonProperty("icon_variant")
        private final String iconVariant;
    }

    /** Applicable, resolved delivery values only. */
    @Getter
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Configuration {
        /** Shield charges. */
        private final Integer charges;
        /** Challenge scope of a shield or a boost. */
        @JsonProperty("applicable_challenges")
        private final ChallengeApplicability applicableChallenges;
        /** Whether a shield or a boost can be used in exams; absent otherwise. */
        @JsonProperty("usable_in_exams")
        private final Boolean usableInExams;
        /** Boost multiplier. */
        private final BigDecimal multiplier;
        /** Boost duration mode. */
        @JsonProperty("boost_mode")
        private final BoostMode boostMode;
        /** TTL minutes. */
        @JsonProperty("duration_minutes")
        private final Integer durationMinutes;
        /** Per-exam covered attempts. */
        private final Integer attempts;
        /** Per-exam consumption rule. */
        @JsonProperty("consumption_rule")
        private final ConsumptionRule consumptionRule;
        /** Configured AI credits quantity. */
        @JsonProperty("credits_quantity")
        private final Integer creditsQuantity;

    }
}
