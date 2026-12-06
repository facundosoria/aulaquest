package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Objects;

/** Independent, typed prize values copied from an offer without live relations. */
@Embeddable
@Getter
@Builder(toBuilder = true)
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AuctionItemSnapshot {

    /** Template business identity at snapshot time. */
    @Column(name = "item_template_id", length = CourseCatalogOfferEntity.TEMPLATE_ID_LENGTH)
    private String templateId;

    /** Display name supplied by the professor. */
    @Column(name = "item_name", length = CourseCatalogOfferEntity.NAME_LENGTH)
    private String itemName;

    /** Optional original prize description. */
    @Column(name = "item_description", length = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
    private String itemDescription;

    /** Prize category, independent of subsequent catalog edits. */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ItemType itemType;

    /** Configured shield charges, never replaced by a template default. */
    @Column(name = "item_charges")
    private Integer charges;

    /** Configured scope of a shield or a boost. */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_applicable_challenges", length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChallengeApplicability applicableChallenges;

    /** Whether a shield or a boost can be used in exams; null for any other item. */
    @Column(name = "item_usable_in_exams")
    private Boolean usableInExams;

    /** Configured XP or coin multiplier. */
    @Column(name = "item_multiplier", precision = CourseCatalogOfferEntity.MULTIPLIER_PRECISION,
            scale = CourseCatalogOfferEntity.MULTIPLIER_SCALE)
    private BigDecimal multiplier;

    /** Configured boost modality. */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_boost_mode", length = CourseCatalogOfferEntity.MODE_ENUM_LENGTH)
    private BoostMode boostMode;

    /** Configured TTL in minutes. */
    @Column(name = "item_duration_minutes")
    private Integer durationMinutes;

    /** Configured evaluations covered by a PER_EXAM boost. */
    @Column(name = "item_attempts")
    private Integer attempts;

    /** Configured boost consumption rule. */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_consumption_rule", length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ConsumptionRule consumptionRule;

    /** Optional life configuration retained without implementing delivery. */
    @Column(name = "item_lives_granted")
    private Integer livesGranted;

    /** Configured AI credits quantity. */
    @Column(name = "item_credits_quantity")
    private Integer creditsQuantity;

    /**
     * Icon shape (DEC-046): the source offer's, or the one derived from the
     * configuration for a template lot. Presentation only.
     */
    @Column(name = "icon_shape")
    private Integer iconShape;

    /** Icon colour variant, with {@link #iconShape}. */
    @Column(name = "icon_variant", length = ItemIcon.VARIANT_LENGTH)
    private String iconVariant;

    /**
     * Copies every delivery value without retaining the mutable source offer.
     * @param offer source catalog offer
     * @return independent immutable snapshot
     */
    public static AuctionItemSnapshot fromOffer(CourseCatalogOfferEntity offer) {
        Objects.requireNonNull(offer, "Source offer is required");
        return builder().templateId(offer.getTemplateId())
                .itemName(offer.getCustomName()).itemDescription(offer.getCustomDescription())
                .itemType(offer.getItemType()).charges(offer.getCharges())
                .applicableChallenges(offer.getApplicableChallenges())
                .usableInExams(offer.isUsableInExams())
                .multiplier(offer.getMultiplier()).boostMode(offer.getBoostMode())
                .durationMinutes(offer.getDurationMinutes()).attempts(offer.getAttempts())
                .consumptionRule(offer.getConsumptionRule()).livesGranted(offer.getLivesGranted())
                .creditsQuantity(offer.getCreditsQuantity())
                .iconShape(offer.getIconShape()).iconVariant(offer.getIconVariant())
                .build();
    }

    /**
     * Resolves a standalone unit lot from template delivery defaults.
     * @param template source of resolved item values
     * @return independent snapshot without catalog price or stock
     */
    public static AuctionItemSnapshot fromTemplate(BaseTemplateEntity template) {
        Objects.requireNonNull(template, "Source template is required");
        return withDerivedIcon(builder().templateId(template.getTemplateId())
                .itemName(template.getName()).itemDescription(template.getDescription())
                .itemType(template.getItemType()).charges(template.getDefaultCharges())
                .applicableChallenges(template.getDefaultApplicableChallenges())
                .usableInExams(template.isDefaultUsableInExams())
                .multiplier(template.getDefaultMultiplier()).boostMode(template.getDefaultBoostMode())
                .durationMinutes(template.getDefaultDurationMinutes()).attempts(template.getDefaultAttempts())
                .consumptionRule(template.getDefaultConsumptionRule())
                .livesGranted(template.getDefaultLivesGranted())
                .creditsQuantity(template.getDefaultCreditsQuantity()).build());
    }

    /**
     * Freezes final resolved delivery values with template-owned identity.
     * @param template authoritative template identity and type
     * @param resolved final presentation and delivery configuration
     * @return independent complete snapshot
     */
    public static AuctionItemSnapshot fromTemplate(BaseTemplateEntity template, AuctionItemSnapshot resolved) {
        Objects.requireNonNull(template, "Source template is required");
        Objects.requireNonNull(resolved, "Resolved lot is required");
        AuctionItemSnapshot snapshot = withDerivedIcon(resolved.toBuilder()
                .templateId(template.getTemplateId()).itemType(template.getItemType()).build());
        snapshot.requireComplete();
        return snapshot;
    }

    /**
     * Gives a lot without a source offer the icon the professor picked
     * (DEC-046) or, for what was not picked, the shape its configuration
     * implies and the default colour.
     * @param lot resolved lot
     * @return copy with the picked or derived icon
     */
    private static AuctionItemSnapshot withDerivedIcon(AuctionItemSnapshot lot) {
        Integer shape = lot.iconShape != null ? lot.iconShape
                : ItemIcon.derivedShape(lot.itemType, lot.charges, lot.livesGranted, lot.multiplier);
        String variant = lot.iconVariant != null ? lot.iconVariant : ItemIcon.DEFAULT_VARIANT;
        return lot.toBuilder().iconShape(shape).iconVariant(variant).build();
    }

    /** Rejects a prize that cannot be delivered from its stored values alone. */
    public void requireComplete() {
        boolean identityPresent = templateId != null && !templateId.isBlank()
                && itemName != null && !itemName.isBlank() && itemType != null;
        if (!identityPresent || !hasDeliveryConfiguration()) {
            throw new IllegalStateException("An opened auction requires a complete item snapshot");
        }
    }

    /**
     * Checks required delivery values according to the stored category.
     * @return whether all type-specific delivery parameters are present
     */
    private boolean hasDeliveryConfiguration() {
        if (itemType == ItemType.SHIELD) {
            return positive(charges) && applicableChallenges != null && usableInExams != null;
        }
        if (itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS) {
            return multiplier != null && boostMode != null
                    && (boostMode == BoostMode.TTL ? positive(durationMinutes)
                    : positive(attempts) && consumptionRule != null);
        }
        if (itemType == ItemType.LIFE) {
            return positive(livesGranted);
        }
        return itemType == ItemType.AI_CREDITS && positive(creditsQuantity);
    }

    /**
     * Checks a configured count without supplying a default.
     * @param count configured count
     * @return whether the count is positive
     */
    private static boolean positive(Integer count) {
        return count != null && count > 0;
    }
}
