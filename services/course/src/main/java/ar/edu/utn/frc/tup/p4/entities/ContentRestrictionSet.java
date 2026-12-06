package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Aggregate root for the access restrictions owned by a content element.
 * Both sections and activities own configuration through the same write
 * path; the reads expose it so that Roadmap can evaluate it against its own
 * student progress.
 */
@Entity
@Table(name = "content_restriction_set")
@Getter
@Setter
@NoArgsConstructor
public class ContentRestrictionSet {

    /** Maximum persisted length of a logical operator. */
    public static final int MAX_OPERATOR_LENGTH = 10;

    /** Maximum persisted length of an unmet presentation policy. */
    public static final int MAX_ON_UNMET_LENGTH = 10;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Section target of this restriction set. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_section_id")
    private CourseSection courseSection;

    /** Activity target of this restriction set. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_activity_id")
    private CourseActivity courseActivity;

    /** Flat logical operator for the active conditions. */
    @Enumerated(EnumType.STRING)
    @Column(name = "combination_operator", nullable = false,
            length = MAX_OPERATOR_LENGTH)
    private RestrictionOperator operator;

    /** Student presentation behavior when the conditions are unmet. */
    @Enumerated(EnumType.STRING)
    @Column(name = "on_unmet", nullable = false, length = MAX_ON_UNMET_LENGTH)
    private RestrictionOnUnmet onUnmet;

    /** Current and historical child conditions. */
    @OneToMany(mappedBy = "restrictionSet", cascade = CascadeType.ALL)
    @OrderBy("position ASC, createdDatetime ASC")
    private List<ContentRestrictionCondition> conditions = new ArrayList<>();

    /** Creation instant normalized by the persistence layer. */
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

    /**
     * Creates an active restriction set for a section.
     *
     * @param section target section
     * @param actor authenticated creator
     */
    public ContentRestrictionSet(CourseSection section, UUID actor) {
        this.courseSection = section;
        this.operator = RestrictionOperator.ALL;
        this.onUnmet = RestrictionOnUnmet.LOCKED;
        this.active = true;
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        this.createdDatetime = now;
        this.lastUpdatedDatetime = now;
    }

    /**
     * Creates the active unrestricted default for an activity.
     *
     * @param activity target activity
     * @param actor authenticated creator, or null for a read-only default
     */
    public ContentRestrictionSet(CourseActivity activity, UUID actor) {
        this.courseActivity = activity;
        this.operator = RestrictionOperator.ALL;
        this.onUnmet = RestrictionOnUnmet.LOCKED;
        this.active = true;
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        this.createdDatetime = now;
        this.lastUpdatedDatetime = now;
    }

    /** Initializes defaults required for persistence. */
    @PrePersist
    public void prePersist() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (createdDatetime == null) {
            createdDatetime = now;
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
        if (operator == null) {
            operator = RestrictionOperator.ALL;
        }
        if (onUnmet == null) {
            onUnmet = RestrictionOnUnmet.LOCKED;
        }
        if (conditions == null) {
            conditions = new ArrayList<>();
        }
    }

    /**
     * Applies the scalar configuration and records its authenticated editor.
     *
     * @param newOperator logical operator
     * @param newOnUnmet unmet presentation behavior
     * @param actor authenticated editor
     */
    public void configure(RestrictionOperator newOperator,
                          RestrictionOnUnmet newOnUnmet, UUID actor) {
        this.operator = newOperator;
        this.onUnmet = newOnUnmet;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = OffsetDateTime.now(ZoneOffset.UTC);
    }

    /**
     * Deactivates every current condition while preserving its history.
     *
     * @param actor authenticated editor
     */
    public void deactivateCurrentConditions(UUID actor) {
        getConditions().stream()
                .filter(ContentRestrictionCondition::isActive)
                .forEach(condition -> condition.deactivate(actor));
    }

    /**
     * Adds a newly configured active condition to this aggregate.
     *
     * @param condition active condition to attach
     */
    public void addCondition(ContentRestrictionCondition condition) {
        if (conditions == null) {
            conditions = new ArrayList<>();
        }
        condition.setRestrictionSet(this);
        conditions.add(condition);
    }

    /**
     * Returns active conditions in their stable configured order.
     *
     * @return immutable active-condition view
     */
    public List<ContentRestrictionCondition> getActiveConditions() {
        if (conditions == null) {
            return List.of();
        }
        return conditions.stream()
                .filter(ContentRestrictionCondition::isActive)
                .toList();
    }
}
