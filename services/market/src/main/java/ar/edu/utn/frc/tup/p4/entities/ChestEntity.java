package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Chest of a course: a fixed-price offer that gives one random prize,
 * configured by a professor (US-12002, DEC-031, DEC-032).
 *
 * <p>Its prizes are {@link ChestRewardEntity} rows that reference it by
 * {@code chest_id}. This entity only persists the configuration:
 * validations, warnings and state transitions belong to the management
 * service (Tasks #12007 and #12009).</p>
 */
@Entity
@Table(name = "chests",
        uniqueConstraints = @UniqueConstraint(name = ChestEntity.ID_ORGANIZATION_CONSTRAINT,
                columnNames = {"id", "organization_id"}),
        indexes = @Index(name = "idx_chest_course_status",
                columnList = "organization_id, course_id, status, deleted"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChestEntity {

    /**
     * Name of the database unique constraint on {@code (id, organization_id)},
     * the target of the composite foreign key of the chest's prizes.
     */
    public static final String ID_ORGANIZATION_CONSTRAINT = "uk_chest_id_organization";

    /**
     * Default weight of the common rarity (DEC-032).
     */
    public static final int DEFAULT_WEIGHT_COMMON = 60;

    /**
     * Default weight of the rare rarity (DEC-032).
     */
    public static final int DEFAULT_WEIGHT_RARE = 25;

    /**
     * Default weight of the epic rarity (DEC-032).
     */
    public static final int DEFAULT_WEIGHT_EPIC = 12;

    /**
     * Default weight of the legendary rarity (DEC-032).
     */
    public static final int DEFAULT_WEIGHT_LEGENDARY = 3;

    /**
     * Internal primary key.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the professor who created the chest. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Course cohort that owns the chest.
     */
    @Column(name = "course_id", nullable = false, length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String courseId;

    /**
     * Professor who created the chest.
     */
    @Column(name = "created_by", nullable = false, length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String createdBy;

    /**
     * Name shown to students.
     */
    @Column(name = "name", nullable = false, length = CourseCatalogOfferEntity.NAME_LENGTH)
    private String name;

    /**
     * Optional description shown to students.
     */
    @Column(name = "description", length = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
    private String description;

    /**
     * Fixed price in course coins.
     */
    @Column(name = "coin_price", nullable = false)
    private Integer coinPrice;

    /**
     * Lifecycle status; a new chest starts as a draft.
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestStatus status = ChestStatus.DRAFT;

    /**
     * Draw weight of the common rarity.
     */
    @Builder.Default
    @Column(name = "weight_common", nullable = false)
    private Integer weightCommon = DEFAULT_WEIGHT_COMMON;

    /**
     * Draw weight of the rare rarity.
     */
    @Builder.Default
    @Column(name = "weight_rare", nullable = false)
    private Integer weightRare = DEFAULT_WEIGHT_RARE;

    /**
     * Draw weight of the epic rarity.
     */
    @Builder.Default
    @Column(name = "weight_epic", nullable = false)
    private Integer weightEpic = DEFAULT_WEIGHT_EPIC;

    /**
     * Draw weight of the legendary rarity.
     */
    @Builder.Default
    @Column(name = "weight_legendary", nullable = false)
    private Integer weightLegendary = DEFAULT_WEIGHT_LEGENDARY;

    /**
     * Whether students see each prize's probability before buying; on by
     * default (DEC-035).
     */
    @Builder.Default
    @Column(name = "show_probabilities", nullable = false)
    private Boolean showProbabilities = Boolean.TRUE;

    /**
     * Optional maximum of chests per student within {@link #limitPeriod};
     * empty means no limit.
     */
    @Column(name = "max_per_student")
    private Integer maxPerStudent;

    /**
     * Period of {@link #maxPerStudent}; empty when there is no limit.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "limit_period", length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestLimitPeriod limitPeriod;

    /**
     * Icon shape chosen by the professor, up to
     * {@link ItemIcon#CHEST_MAX_SHAPE}; {@link ItemIcon#DEFAULT_SHAPE} when
     * omitted.
     */
    @Builder.Default
    @Column(name = "icon_shape", nullable = false)
    private Integer iconShape = ItemIcon.DEFAULT_SHAPE;

    /**
     * Icon colour variant chosen by the professor, one of
     * {@link ItemIcon#VARIANTS} or a {@code #rrggbb} tint;
     * {@link ItemIcon#DEFAULT_VARIANT} when omitted.
     */
    @Builder.Default
    @Column(name = "icon_variant", nullable = false, length = ItemIcon.VARIANT_LENGTH)
    private String iconVariant = ItemIcon.DEFAULT_VARIANT;

    /**
     * Logical delete flag.
     */
    @Builder.Default
    @Column(name = "deleted", nullable = false)
    private Boolean deleted = Boolean.FALSE;

    /**
     * Optimistic-locking version; also serializes edits of the prizes.
     */
    @Version
    @Setter(AccessLevel.NONE)
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Insertion timestamp, immutable after persistence.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Last update timestamp.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Fills the defaults left empty by setters and initializes the audit
     * timestamps.
     */
    @PrePersist
    protected void beforeInsert() {
        if (status == null) {
            status = ChestStatus.DRAFT;
        }
        if (weightCommon == null) {
            weightCommon = DEFAULT_WEIGHT_COMMON;
        }
        if (weightRare == null) {
            weightRare = DEFAULT_WEIGHT_RARE;
        }
        if (weightEpic == null) {
            weightEpic = DEFAULT_WEIGHT_EPIC;
        }
        if (weightLegendary == null) {
            weightLegendary = DEFAULT_WEIGHT_LEGENDARY;
        }
        if (showProbabilities == null) {
            showProbabilities = Boolean.TRUE;
        }
        if (iconShape == null) {
            iconShape = ItemIcon.DEFAULT_SHAPE;
        }
        if (iconVariant == null) {
            iconVariant = ItemIcon.DEFAULT_VARIANT;
        }
        if (deleted == null) {
            deleted = Boolean.FALSE;
        }
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    /**
     * Marks the chest as edited so that saving it always increments its
     * version, also when only its prizes changed: prizes have no JPA
     * association with the chest (US-12002 T05).
     */
    public void markEdited() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * Refreshes the update timestamp.
     */
    @PreUpdate
    protected void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
