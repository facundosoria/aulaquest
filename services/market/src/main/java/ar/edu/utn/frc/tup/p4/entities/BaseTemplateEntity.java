package ar.edu.utn.frc.tup.p4.entities;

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

/**
 * Entity representing a platform-wide base template from which
 * professors curate course catalog offers. Stores the default value
 * of every configurable parameter; professors may change them freely.
 */
@Entity
@Table(name = "item_base_templates", indexes = {
        @Index(name = "idx_template_active_deleted", columnList = "active, deleted"),
        @Index(name = "idx_template_item_type", columnList = "item_type")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BaseTemplateEntity {

    /**
     * Column length for template identifier.
     */
    public static final int TEMPLATE_ID_LENGTH = 50;

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Column length for boost mode enum.
     */
    public static final int BOOST_MODE_LENGTH = 20;

    /**
     * Column length for template name.
     */
    public static final int NAME_LENGTH = 150;

    /**
     * Column length for description.
     */
    public static final int DESCRIPTION_LENGTH = 500;

    /**
     * Column length for icon identifier.
     */
    public static final int ICON_LENGTH = 50;

    /**
     * Decimal precision for multiplier factor.
     */
    public static final int MULTIPLIER_PRECISION = 4;

    /**
     * Decimal scale for multiplier factor.
     */
    public static final int MULTIPLIER_SCALE = 2;

    /**
     * Lowest multiplier a boost may define (x1.10).
     */
    public static final BigDecimal MIN_MULTIPLIER = new BigDecimal("1.10");

    /**
     * Unique identifier for the base template.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Business key identifying the template (e.g., "tpl-shield-base").
     */
    @Column(name = "template_id", nullable = false, unique = true, length = TEMPLATE_ID_LENGTH)
    private String templateId;

    /**
     * Item category or family.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = ENUM_LENGTH)
    private ItemType itemType;

    /**
     * Default display name for the template.
     */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /**
     * Plain-language description of what the item does.
     */
    @Column(name = "description", length = DESCRIPTION_LENGTH)
    private String description;

    /**
     * Icon identifier for the template (e.g., "shield-rune", "heart-flask").
     */
    @Column(name = "icon", length = ICON_LENGTH)
    private String icon;

    /**
     * Default price in course coins.
     */
    @Column(name = "default_coin_price", nullable = false)
    private Integer defaultCoinPrice;

    /**
     * Default failed attempts absorbed before depletion (SHIELD).
     */
    @Column(name = "default_charges")
    private Integer defaultCharges;

    /**
     * Default challenge scope where the shield or the boost is effective.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "default_applicable_challenges", length = ENUM_LENGTH)
    private ChallengeApplicability defaultApplicableChallenges;

    /** Default exam eligibility for shield and boost items. */
    @Column(name = "default_usable_in_exams", nullable = false)
    private boolean defaultUsableInExams;

    /**
     * Default multiplier factor (BOOST_XP, BOOST_COINS).
     */
    @Column(name = "default_multiplier", precision = MULTIPLIER_PRECISION, scale = MULTIPLIER_SCALE)
    private BigDecimal defaultMultiplier;

    /**
     * Default boost duration mode: TTL or PER_EXAM.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "default_boost_mode", length = BOOST_MODE_LENGTH)
    private BoostMode defaultBoostMode;

    /**
     * Default active duration in minutes for TTL boosts.
     */
    @Column(name = "default_duration_minutes")
    private Integer defaultDurationMinutes;

    /**
     * Default number of evaluations covered for PER_EXAM boosts.
     */
    @Column(name = "default_attempts")
    private Integer defaultAttempts;

    /**
     * Default attempt consumption rule for PER_EXAM boosts.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "default_consumption_rule", length = ENUM_LENGTH)
    private ConsumptionRule defaultConsumptionRule;

    /**
     * Default number of lives restored (LIFE).
     */
    @Column(name = "default_lives_granted")
    private Integer defaultLivesGranted;

    /**
     * Default number of AI credits granted (AI_CREDITS).
     */
    @Column(name = "default_credits_quantity")
    private Integer defaultCreditsQuantity;

    /**
     * Whether the Market team offers this template to professors.
     * Defaults to true on construction, including JSON deserialization.
     */
    @Builder.Default
    @Column(name = "active", nullable = false)
    private Boolean active = Boolean.TRUE;

    /**
     * Soft delete indicator.
     * Defaults to false on construction, including JSON deserialization.
     */
    @Builder.Default
    @Column(name = "deleted", nullable = false)
    private Boolean deleted = Boolean.FALSE;

    /**
     * Timestamp when the template was created. Set by {@link #prePersist()}
     * so it reflects the actual insertion time.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the template was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Lifecycle callback before insertion. Sets the audit timestamps and
     * restores the flag defaults if they were cleared after construction.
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
    }

    /**
     * Lifecycle callback before update.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
