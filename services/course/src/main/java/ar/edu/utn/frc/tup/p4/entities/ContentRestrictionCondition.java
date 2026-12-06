package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** One typed condition belonging to a content restriction set. */
@Entity
@Table(name = "content_restriction_condition")
@Getter
@Setter
@NoArgsConstructor
public class ContentRestrictionCondition {

    /** Maximum persisted length of a condition discriminator. */
    public static final int MAX_TYPE_LENGTH = 32;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Owning restriction set. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "restriction_set_id", nullable = false)
    private ContentRestrictionSet restrictionSet;

    /** Condition discriminator. */
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false, length = MAX_TYPE_LENGTH)
    private RestrictionConditionType type;

    /** Inclusive opening instant for a DATE condition. */
    @Column(name = "available_from")
    private OffsetDateTime availableFrom;

    /** Exclusive closing instant for a DATE condition. */
    @Column(name = "available_until")
    private OffsetDateTime availableUntil;

    /** Referenced group for a GROUP condition. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cohort_group_id")
    private CohortGroup cohortGroup;

    /** Referenced prerequisite for a SECTION_COMPLETED condition. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "required_section_id")
    private CourseSection requiredSection;

    /** Stable order inside the configured set. */
    @Column(name = "position", nullable = false)
    private int position;

    /** Creation instant. */
    @Column(name = "created_datetime", nullable = false)
    private OffsetDateTime createdDatetime;

    /** Authenticated creator identifier. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last modification instant. */
    @Column(name = "last_updated_datetime", nullable = false)
    private OffsetDateTime lastUpdatedDatetime;

    /** Authenticated last editor identifier. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** Initializes persistence timestamps when omitted. */
    @PrePersist
    public void prePersist() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (createdDatetime == null) {
            createdDatetime = now;
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
    }

    /**
     * Builds a DATE condition.
     * @param from inclusive opening instant
     * @param until exclusive closing instant
     * @param conditionPosition stable position
     * @param actor authenticated creator
     * @return active DATE condition
     */
    public static ContentRestrictionCondition date(OffsetDateTime from,
                                                    OffsetDateTime until,
                                                    int conditionPosition,
                                                    UUID actor) {
        ContentRestrictionCondition condition = base(
                RestrictionConditionType.DATE, conditionPosition, actor);
        condition.availableFrom = from;
        condition.availableUntil = until;
        return condition;
    }

    /**
     * Builds a GROUP condition.
     *
     * @param group referenced active cohort group
     * @param conditionPosition stable position
     * @param actor authenticated creator
     * @return active GROUP condition
     */
    public static ContentRestrictionCondition group(CohortGroup group,
                                                     int conditionPosition,
                                                     UUID actor) {
        ContentRestrictionCondition condition = base(
                RestrictionConditionType.GROUP, conditionPosition, actor);
        condition.cohortGroup = group;
        return condition;
    }

    /**
     * Builds a SECTION_COMPLETED condition.
     *
     * @param section section that must be completed first
     * @param conditionPosition stable position
     * @param actor authenticated creator
     * @return active prerequisite condition
     */
    public static ContentRestrictionCondition sectionCompleted(CourseSection section,
                                                                int conditionPosition,
                                                                UUID actor) {
        ContentRestrictionCondition condition = base(
                RestrictionConditionType.SECTION_COMPLETED, conditionPosition, actor);
        condition.requiredSection = section;
        return condition;
    }

    /**
     * Preserves this condition as inactive history.
     *
     * @param actor authenticated editor
     */
    public void deactivate(UUID actor) {
        this.active = false;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static ContentRestrictionCondition base(RestrictionConditionType type,
                                                     int conditionPosition,
                                                     UUID actor) {
        ContentRestrictionCondition condition = new ContentRestrictionCondition();
        condition.type = type;
        condition.position = conditionPosition;
        condition.active = true;
        condition.createdUser = actor;
        condition.lastUpdatedUser = actor;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        condition.createdDatetime = now;
        condition.lastUpdatedDatetime = now;
        return condition;
    }
}
