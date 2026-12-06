package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing an offer in a course cohort catalog.
 */
@Entity
@Table(name = "course_catalog_offers", indexes = {
        @Index(name = "idx_offer_course_status", columnList = "organization_id, course_id, active, deleted"),
        @Index(name = "idx_offer_item_type", columnList = "item_type")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CourseCatalogOfferEntity {

    /**
     * Column length for course identifier.
     */
    public static final int COURSE_ID_LENGTH = 100;

    /**
     * Column length for template identifier.
     */
    public static final int TEMPLATE_ID_LENGTH = 50;

    /**
     * Partial unique index: one offer per robot skin, course and organization.
     */
    public static final String ROBOT_SKIN_PER_COURSE_INDEX = "uk_offers_robot_skin_per_course";

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Column length for mode enum string representations.
     */
    public static final int MODE_ENUM_LENGTH = 20;

    /**
     * Column length for custom name.
     */
    public static final int NAME_LENGTH = 150;

    /**
     * Maximum finite stock accepted on publication or an explicit stock edit.
     */
    public static final int MAX_TOTAL_STOCK = 500;

    /**
     * Maximum coin price accepted on publication or an explicit price edit.
     */
    public static final int MAX_COIN_PRICE = 999_999;

    /**
     * Maximum AI credits in one package, the same limit the publication
     * form shows.
     */
    public static final int MAX_CREDITS_QUANTITY = 10_000;

    /**
     * Column length for custom description.
     */
    public static final int DESCRIPTION_LENGTH = 500;

    /**
     * Decimal precision for multiplier factor.
     */
    public static final int MULTIPLIER_PRECISION = 4;

    /**
     * Decimal scale for multiplier factor.
     */
    public static final int MULTIPLIER_SCALE = 2;

    /**
     * Default value for {@code unitsSold} applied by {@link #prePersist()} when unset.
     */
    private static final int DEFAULT_UNITS_SOLD = 0;

    /**
     * Unique identifier for the catalog offer.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the caller who published the offer. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Course cohort identifier to which this offer belongs.
     */
    @Column(name = "course_id", nullable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /**
     * Identifier of the base template used to curate this offer.
     */
    @Column(name = "template_id", nullable = false, length = TEMPLATE_ID_LENGTH)
    private String templateId;

    /**
     * Item category or family.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = ENUM_LENGTH)
    private ItemType itemType;

    /**
     * Custom display name given by the professor.
     */
    @Column(name = "custom_name", nullable = false, length = NAME_LENGTH)
    private String customName;

    /**
     * Custom description detailing mechanics or context.
     */
    @Column(name = "custom_description", length = DESCRIPTION_LENGTH)
    private String customDescription;

    /**
     * Price in course coins.
     */
    @Column(name = "coin_price", nullable = false)
    private Integer coinPrice;

    /**
     * Total stock pool for the cohort. Null indicates unlimited availability.
     */
    @Column(name = "total_stock")
    private Integer totalStock;

    /**
     * Currently available unreserved stock. Null indicates unlimited availability.
     */
    @Column(name = "available_stock")
    private Integer availableStock;

    /**
     * Indicates whether the offer is active and visible in the student storefront.
     */
    @Column(name = "active", nullable = false)
    private Boolean active;

    /**
     * Soft delete indicator for audit trail compliance.
     */
    @Column(name = "deleted", nullable = false)
    private Boolean deleted;

    /**
     * Instant after which this offer is no longer available in the storefront.
     * Null means that publication does not expire automatically.
     */
    @Column(name = "publication_expires_at")
    private LocalDateTime publicationExpiresAt;

    /**
     * Configured publication duration in whole minutes. Null means the offer
     * has no own duration and stays published until the cohort cutoff.
     */
    @Column(name = "publication_duration_minutes")
    private Integer publicationDurationMinutes;

    /**
     * Own publication balance in seconds: frozen while inactive, and the
     * balance at {@code publicationActivatedAt} while active. Null means no
     * own duration.
     */
    @Column(name = "publication_remaining_seconds")
    private Long publicationRemainingSeconds;

    /**
     * Start of the current activation period; null while inactive and for
     * legacy active rows not yet moved to the duration model.
     */
    @Column(name = "publication_activated_at")
    private LocalDateTime publicationActivatedAt;

    /**
     * Cohort cutoff snapshot taken when the professor creates or edits the
     * offer. Null until the cohort is consulted for the first time.
     */
    @Column(name = "publication_cohort_cutoff_at")
    private LocalDateTime publicationCohortCutoffAt;

    /**
     * Instant the publication expired for good. A non-null value is final:
     * the offer never becomes published again.
     */
    @Column(name = "publication_expired_at")
    private LocalDateTime publicationExpiredAt;

    /**
     * Number of failed test attempts absorbed before depletion (for SHIELD).
     */
    @Column(name = "charges")
    private Integer charges;

    /**
     * Challenge scope where the shield or the boost is effective.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "applicable_challenges", length = ENUM_LENGTH)
    private ChallengeApplicability applicableChallenges;

    /** Whether this item may also be used in graded exams. */
    @Column(name = "usable_in_exams", nullable = false)
    private boolean usableInExams;

    /**
     * Multiplier factor for XP or coin boosts.
     */
    @Column(name = "multiplier", precision = MULTIPLIER_PRECISION, scale = MULTIPLIER_SCALE)
    private BigDecimal multiplier;

    /**
     * Boost duration mode: TTL or PER_EXAM.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "boost_mode", length = MODE_ENUM_LENGTH)
    private BoostMode boostMode;

    /**
     * Active duration in minutes for TTL boosts.
     */
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    /**
     * Number of evaluations covered for PER_EXAM boosts.
     */
    @Column(name = "attempts")
    private Integer attempts;

    /**
     * Attempt consumption rule for PER_EXAM boosts.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "consumption_rule", length = ENUM_LENGTH)
    private ConsumptionRule consumptionRule;

    /**
     * Number of lives restored by this potion.
     */
    @Column(name = "lives_granted")
    private Integer livesGranted;

    /**
     * AI credits granted by this offer (AI_CREDITS).
     */
    @Column(name = "credits_quantity")
    private Integer creditsQuantity;

    /**
     * Capacity pool identifier linked to this offer (AI_CREDITS).
     */
    @Column(name = "capacity_pool_id")
    private UUID capacityPoolId;

    /**
     * Icon shape chosen by the professor, within the item type range of
     * {@link ItemIcon#maxShape}; {@link ItemIcon#DEFAULT_SHAPE} when omitted.
     */
    @Column(name = "icon_shape", nullable = false)
    private Integer iconShape;

    /**
     * Icon colour variant chosen by the professor, one of
     * {@link ItemIcon#VARIANTS}; {@link ItemIcon#DEFAULT_VARIANT} when omitted.
     */
    @Column(name = "icon_variant", nullable = false, length = ItemIcon.VARIANT_LENGTH)
    private String iconVariant;

    /**
     * Count of units already sold for this offer, independent of {@code totalStock}/
     * {@code availableStock}. Persisted with a SQL default so {@code ddl-auto=update}
     * can add the column to a populated table; always {@code 0} at publish time.
     * Incremented atomically in the same transaction as an order becomes CONFIRMED.
     */
    @Column(name = "units_sold", nullable = false, columnDefinition = "integer default 0")
    private Integer unitsSold;

    /**
     * Timestamp when the offer was created.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the offer was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Checks whether the publication has expired at the given instant.
     *
     * @param now current time
     * @return whether the offer expired for good or its deadline has passed
     */
    public boolean isExpiredAt(LocalDateTime now) {
        return publicationExpiredAt != null
                || publicationExpiresAt != null && !publicationExpiresAt.isAfter(now);
    }

    /**
     * Resolves current status conservatively for nullable historical flags.
     *
     * @return true only for explicitly active, non-deleted offers
     */
    public boolean isEffectivelyActive() {
        return Boolean.TRUE.equals(active) && !Boolean.TRUE.equals(deleted);
    }

    /**
     * Checks publication availability without changing the manual active flag.
     *
     * @param now current time
     * @return whether the offer is still published at the given time
     */
    public boolean isPublishedAt(LocalDateTime now) {
        return isEffectivelyActive() && !isExpiredAt(now);
    }

    /**
     * Units one purchase of this offer delivers: the lives it grants for a
     * life, and 1 for any other item type. A life's {@code livesGranted} is
     * returned as stored, so a missing or non-positive value (only corrupted
     * data: offers are validated on creation) stays visible to the caller,
     * which must not report it as a purchased quantity.
     *
     * @return the units per purchase; for a life, possibly null or below 1
     */
    public Integer unitsPerPurchase() {
        if (itemType == ItemType.LIFE) {
            return livesGranted;
        }
        return 1;
    }

    /**
     * Lifecycle callback before insertion.
     */
    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.active == null) {
            this.active = Boolean.TRUE;
        }
        if (this.deleted == null) {
            this.deleted = Boolean.FALSE;
        }
        if (this.unitsSold == null) {
            this.unitsSold = DEFAULT_UNITS_SOLD;
        }
        if (this.iconShape == null) {
            this.iconShape = ItemIcon.DEFAULT_SHAPE;
        }
        if (this.iconVariant == null) {
            this.iconVariant = ItemIcon.DEFAULT_VARIANT;
        }
    }

    /**
     * Lifecycle callback before update.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
