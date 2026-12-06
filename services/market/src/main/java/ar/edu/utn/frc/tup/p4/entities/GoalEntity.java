package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Entity representing a collective goal (`goal`) proposed by a professor in a
 * course cohort (US-9464, section 8.1).
 *
 * <p>The {@link #status} field is guarded by {@link #transitionTo(GoalStatus)}
 * and {@link #publish()}; its Lombok setter is suppressed, so JPA hydration
 * and the builder are the only other writers. Discarding a
 * {@link GoalStatus#DRAFT} goal is performed via {@link #discard()}, which sets
 * {@code deleted = true} without changing {@link #status} (CA1). Amount
 * mutations and lifecycle hooks enforce the invariant {@code 0 <=
 * confirmedAmount <= committedAmount <= targetAmount} and non-negative amounts,
 * throwing {@link IllegalArgumentException} on violation (CA5).</p>
 */
@Entity
@Table(name = "goal",
       uniqueConstraints = {
               @UniqueConstraint(name = GoalEntity.GOAL_REF_CONSTRAINT,
                                 columnNames = "goal_ref"),
               @UniqueConstraint(name = GoalEntity.ID_ORGANIZATION_CONSTRAINT,
                                 columnNames = {"id", "organization_id"})
       },
       indexes = {
               @Index(name = GoalEntity.COURSE_STATUS_INDEX,
                      columnList = "organization_id, course_id, status"),
               @Index(name = GoalEntity.STATUS_CLOSES_AT_INDEX,
                      columnList = "status, closes_at")
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoalEntity {

    /**
     * Column length for the course cohort identifier.
     */
    public static final int COURSE_ID_LENGTH = 100;

    /**
     * Column length for the professor identifier.
     */
    public static final int PROFESSOR_ID_LENGTH = 100;

    /**
     * Column length for the base template identifier.
     */
    public static final int TEMPLATE_ID_LENGTH = 50;

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Column length for titles and item names (section 3.1: 1..150).
     */
    public static final int TITLE_LENGTH = 150;

    /**
     * Column length for the external benefit icon key.
     */
    public static final int EXTERNAL_ICON_LENGTH = 32;

    /**
     * Column length for descriptions (section 3.1: {@code <= 500}).
     */
    public static final int DESCRIPTION_LENGTH = 500;

    /**
     * Name of the database unique constraint on {@code goal_ref}.
     */
    public static final String GOAL_REF_CONSTRAINT = "uk_goal_goal_ref";

    /**
     * Name of the database unique constraint on {@code (id, organization_id)},
     * the target of the composite foreign keys of the goal's children.
     */
    public static final String ID_ORGANIZATION_CONSTRAINT = "uk_goal_id_organization";

    /**
     * Name of the database composite index on (organization_id, course_id, status).
     */
    public static final String COURSE_STATUS_INDEX = "idx_goal_course_status";

    /**
     * Name of the database composite index on (status, closes_at).
     */
    public static final String STATUS_CLOSES_AT_INDEX = "idx_goal_status_closes_at";

    /**
     * Decimal precision for goal coin amounts, mirroring
     * {@link OrderEntity#PRICE_PRECISION}.
     */
    public static final int PRICE_PRECISION = OrderEntity.PRICE_PRECISION;

    /**
     * Decimal scale for goal coin amounts, mirroring
     * {@link OrderEntity#PRICE_SCALE}.
     */
    public static final int PRICE_SCALE = OrderEntity.PRICE_SCALE;

    /**
     * Internal primary key used as {@code aggregate_id} in outbox events.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the caller who created the goal. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Canonical UUID reference sent as {@code order_id} to Accounting across
     * all holds and settlement commands for this goal (D19). Immutable once
     * persisted.
     */
    @Builder.Default
    @Column(name = "goal_ref", nullable = false, updatable = false)
    private UUID goalRef = UUID.randomUUID();

    /**
     * Course cohort identifier to which this goal belongs.
     */
    @Column(name = "course_id", nullable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /**
     * Identifier of the professor who created the goal (D2).
     */
    @Column(name = "professor_id", nullable = false, length = PROFESSOR_ID_LENGTH)
    private String professorId;

    /**
     * Display title of the collective goal (1..150 characters).
     */
    @Column(name = "title", nullable = false, length = TITLE_LENGTH)
    private String title;

    /**
     * Optional description detailing the collective goal ({@code <= 500}
     * characters).
     */
    @Column(name = "description", length = DESCRIPTION_LENGTH)
    private String description;

    /**
     * Benefit type awarded upon fulfillment: platform item or external (D4).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "benefit_type", nullable = false, length = ENUM_LENGTH)
    private GoalBenefitType benefitType;

    /**
     * Optional source catalog offer identifier when the reward item was copied
     * from an existing course offer (D27).
     */
    @Column(name = "source_offer_id")
    private Long sourceOfferId;

    /**
     * Base template identifier of the copied reward item (D27).
     */
    @Column(name = "template_id", length = TEMPLATE_ID_LENGTH)
    private String templateId;

    /**
     * Copied item category when {@link #benefitType} is
     * {@link GoalBenefitType#ITEM} (D27, D28).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", length = ENUM_LENGTH)
    private ItemType itemType;

    /**
     * Copied display name of the reward item (D27).
     */
    @Column(name = "item_name", length = TITLE_LENGTH)
    private String itemName;

    /**
     * Copied description of the reward item (D27).
     */
    @Column(name = "item_description", length = DESCRIPTION_LENGTH)
    private String itemDescription;

    /**
     * Serialized JSON snapshot of the reward item mechanical configuration
     * (D27). Null when {@link #benefitType} is
     * {@link GoalBenefitType#EXTERNAL}.
     */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "item_configuration")
    private String itemConfiguration;

    /**
     * Copied icon shape of the reward item (DEC-046): the source offer's, or
     * the one derived from the configuration for a template. Null when
     * {@link #benefitType} is {@link GoalBenefitType#EXTERNAL}.
     */
    @Column(name = "icon_shape")
    private Integer iconShape;

    /**
     * Copied icon colour variant of the reward item, with {@link #iconShape}.
     */
    @Column(name = "icon_variant", length = ItemIcon.VARIANT_LENGTH)
    private String iconVariant;

    /**
     * Title of the external benefit when {@link #benefitType} is
     * {@link GoalBenefitType#EXTERNAL} (1..150 characters).
     */
    @Column(name = "external_benefit_title", length = TITLE_LENGTH)
    private String externalBenefitTitle;

    /**
     * Optional description of the external benefit ({@code <= 500}
     * characters).
     */
    @Column(name = "external_benefit_description", length = DESCRIPTION_LENGTH)
    private String externalBenefitDescription;

    /**
     * Optional icon key of the external benefit; {@code null} when none was
     * chosen.
     */
    @Column(name = "external_benefit_icon", length = EXTERNAL_ICON_LENGTH)
    private String externalBenefitIcon;

    /**
     * Total coin amount required to fulfill the goal.
     */
    @Column(name = "target_amount", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal targetAmount;

    /**
     * Total coins currently committed (confirmed holds plus in-flight hold
     * requests, D15).
     */
    @Column(name = "committed_amount", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal committedAmount;

    /**
     * Total coins confirmed in active Accounting holds (D15).
     */
    @Column(name = "confirmed_amount", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal confirmedAmount;

    /**
     * Count of students with a confirmed contribution to this goal.
     */
    @Column(name = "contributors_count", nullable = false)
    private Integer contributorsCount;

    /**
     * Contribution modality: free amount or fixed quota (D3).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "contribution_mode", nullable = false, length = ENUM_LENGTH)
    private GoalContributionMode contributionMode;

    /**
     * Optional minimum coin amount for a student's first contribution in
     * {@link GoalContributionMode#FREE} mode (D14).
     */
    @Column(name = "min_contribution", precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal minContribution;

    /**
     * Optional maximum cumulative coins per student in
     * {@link GoalContributionMode#FREE} mode (D3, D6).
     */
    @Column(name = "max_per_student", precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal maxPerStudent;

    /**
     * Fixed coin quota per student in {@link GoalContributionMode#FIXED} mode
     * (D3, D8).
     */
    @Column(name = "fixed_amount", precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal fixedAmount;

    /**
     * Policy applied to pledged holds if the goal fails to reach the target by
     * {@link #closesAt} (D5).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "on_failure", nullable = false, length = ENUM_LENGTH)
    private GoalFailurePolicy onFailure;

    /**
     * Deadline after which the goal fails if not yet funded (D9).
     */
    @Column(name = "closes_at", nullable = false)
    private LocalDateTime closesAt;

    /**
     * Timestamp when the goal was published ({@link GoalStatus#OPEN}). Null
     * while in {@link GoalStatus#DRAFT}.
     */
    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    /**
     * Requested closing deadline extension pending confirmation from
     * Accounting (US-9477, D20).
     */
    @Column(name = "pending_closes_at")
    private LocalDateTime pendingClosesAt;

    /**
     * Timestamp when the closing deadline extension was requested
     * (US-9477, D20).
     */
    @Column(name = "pending_closes_at_requested_at")
    private LocalDateTime pendingClosesAtRequestedAt;

    /**
     * Timestamp when the closing-soon notification intent was recorded.
     * Null if not yet notified or if reset after extending {@link #closesAt}
     * (US-9479 T03 / Task-9561).
     */
    @Column(name = "closing_soon_notified_at")
    private LocalDateTime closingSoonNotifiedAt;

    /**
     * Current lifecycle state. Mutated only via
     * {@link #transitionTo(GoalStatus)} or {@link #publish()}.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private GoalStatus status;

    /**
     * Optimistic-locking version (CA4). Prevents concurrent lost updates on
     * contributions, edits, and settlement transitions.
     */
    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Logical delete flag used when discarding a draft goal (CA1).
     */
    @Column(name = "deleted", nullable = false)
    private Boolean deleted;

    /**
     * Indicates that the goal course cohort was archived while the goal was
     * in {@link GoalStatus#SETTLING} or {@link GoalStatus#FORFEITING} (D24).
     * Upon charge rejection, transitions directly to CANCELLED.
     */
    @Builder.Default
    @ColumnDefault("false")
    @Column(name = "cancel_pending", nullable = false)
    private Boolean cancelPending = Boolean.FALSE;

    /**
     * Timestamp when the goal row was created.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the goal row was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Moves the goal to the given state, enforcing the canonical
     * {@link GoalStatus} transition table (US-9464 CA1). When transitioning to
     * {@link GoalStatus#OPEN} and {@link #publishedAt} is not yet set,
     * initializes {@link #publishedAt} to the transition timestamp.
     *
     * @param target destination state
     * @throws IllegalGoalStateTransitionException when the transition is not
     *         allowed
     */
    public void transitionTo(GoalStatus target) {
        if (this.status == null || !this.status.canTransitionTo(target)) {
            throw new IllegalGoalStateTransitionException(this.status, target);
        }
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        this.status = target;
        if (target == GoalStatus.OPEN && this.publishedAt == null) {
            this.publishedAt = now;
        }
        this.updatedAt = now;
    }

    /**
     * Publishes a draft goal at the specified timestamp, moving it from
     * {@link GoalStatus#DRAFT} to {@link GoalStatus#OPEN} and setting
     * {@link #publishedAt} to {@code now}.
     *
     * @param now publish timestamp, must not be {@code null}
     * @throws IllegalArgumentException when {@code now} is {@code null}
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#DRAFT}
     */
    public void publish(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("publish timestamp must not be null");
        }
        if (this.status != GoalStatus.DRAFT) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.OPEN);
        }
        this.publishedAt = now.truncatedTo(ChronoUnit.MICROS);
        transitionTo(GoalStatus.OPEN);
    }

    /**
     * Publishes a draft goal at current timestamp, delegating to
     * {@link #publish(LocalDateTime)}.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#DRAFT}
     */
    public void publish() {
        publish(LocalDateTime.now());
    }

    /**
     * Reschedules the closing deadline of the collective goal
     * (US-9479 T03 / Task-9561).
     *
     * <p>If the goal is in {@link GoalStatus#OPEN} status and
     * {@code newClosesAt} is strictly posterior to the current
     * {@link #closesAt}, any previously recorded closing-soon notification
     * timestamp ({@link #closingSoonNotifiedAt}) is cleared so that the
     * background job can warn participants again before the new deadline.
     * Shortening or keeping the same deadline does not reset the
     * notification timestamp.</p>
     *
     * @param newClosesAt the new closing timestamp, must not be null
     * @throws IllegalArgumentException when {@code newClosesAt} is null
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void rescheduleClosesAt(LocalDateTime newClosesAt) {
        if (newClosesAt == null) {
            throw new IllegalArgumentException("newClosesAt must not be null");
        }
        if (this.status == GoalStatus.OPEN && this.closesAt != null && newClosesAt.isAfter(this.closesAt)) {
            this.closingSoonNotifiedAt = null;
        }
        this.closesAt = newClosesAt;
    }

    /**
     * Begins settlement for the goal, transitioning from
     * {@link GoalStatus#OPEN} to {@link GoalStatus#SETTLING}.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#OPEN}
     */
    public void startSettling() {
        if (this.status != GoalStatus.OPEN) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.SETTLING);
        }
        transitionTo(GoalStatus.SETTLING);
    }

    /**
     * Marks the goal as funded once all settlement charges succeed,
     * transitioning from {@link GoalStatus#SETTLING} to
     * {@link GoalStatus#FUNDED}.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#SETTLING}
     */
    public void markFunded() {
        if (this.status != GoalStatus.SETTLING) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.FUNDED);
        }
        transitionTo(GoalStatus.FUNDED);
    }

    /**
     * Reopens a goal after a rejected charge during settlement, transitioning
     * from {@link GoalStatus#SETTLING} back to {@link GoalStatus#OPEN}.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#SETTLING}
     */
    public void reopenAfterRejectedCharge() {
        if (this.status != GoalStatus.SETTLING) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.OPEN);
        }
        transitionTo(GoalStatus.OPEN);
    }

    /**
     * Begins forfeiture when the goal deadline expires with
     * {@link GoalFailurePolicy#FORFEIT}, transitioning from
     * {@link GoalStatus#OPEN}, or from {@link GoalStatus#SETTLING} when the
     * settlement charge was rejected past the deadline (US-9474 T02), to
     * {@link GoalStatus#FORFEITING}.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#OPEN} nor {@link GoalStatus#SETTLING}
     */
    public void startForfeiting() {
        if (this.status != GoalStatus.OPEN && this.status != GoalStatus.SETTLING) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.FORFEITING);
        }
        transitionTo(GoalStatus.FORFEITING);
    }

    /**
     * Transitions the goal to {@link GoalStatus#FAILED}. Valid from
     * {@link GoalStatus#OPEN}, {@link GoalStatus#SETTLING}, or
     * {@link GoalStatus#FORFEITING}.
     *
     * @throws IllegalGoalStateTransitionException when current status cannot
     *         transition to {@link GoalStatus#FAILED}
     */
    public void fail() {
        if (this.status != GoalStatus.OPEN
                && this.status != GoalStatus.SETTLING
                && this.status != GoalStatus.FORFEITING) {
            throw new IllegalGoalStateTransitionException(this.status, GoalStatus.FAILED);
        }
        transitionTo(GoalStatus.FAILED);
    }

    /**
     * Cancels an open goal, or a settling/forfeiting goal whose cohort was
     * archived (cancel_pending = true), transitioning to CANCELLED.
     *
     * @throws IllegalGoalStateTransitionException when current status cannot
     *         transition to {@link GoalStatus#CANCELLED}
     */
    public void cancel() {
        if (this.status == GoalStatus.OPEN) {
            transitionTo(GoalStatus.CANCELLED);
            return;
        }
        if (Boolean.TRUE.equals(this.cancelPending)
                && (this.status == GoalStatus.SETTLING || this.status == GoalStatus.FORFEITING)) {
            transitionTo(GoalStatus.CANCELLED);
            return;
        }
        throw new IllegalGoalStateTransitionException(this.status, GoalStatus.CANCELLED);
    }

    /**
     * Marks cancel_pending when the course cohort is archived while the goal
     * is in {@link GoalStatus#SETTLING} or {@link GoalStatus#FORFEITING}
     * (D24).
     *
     * @throws IllegalStateException when current status is neither
     *         SETTLING nor FORFEITING
     */
    public void markCancelPending() {
        if (this.status != GoalStatus.SETTLING && this.status != GoalStatus.FORFEITING) {
            throw new IllegalStateException(
                    "cancel_pending can only be marked on SETTLING or FORFEITING goals, current status: "
                            + this.status);
        }
        this.cancelPending = Boolean.TRUE;
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Logically discards a draft goal by setting {@code deleted = true}
     * without changing {@link #status} (US-9464 CA1, section 4.1). Only a
     * goal in {@link GoalStatus#DRAFT} may be discarded.
     *
     * @throws IllegalGoalStateTransitionException when {@link #status} is not
     *         {@link GoalStatus#DRAFT}
     */
    public void discard() {
        if (this.status != GoalStatus.DRAFT) {
            throw new IllegalGoalStateTransitionException(this.status, null);
        }
        this.deleted = Boolean.TRUE;
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Requests an extension for the goal's closing deadline, setting
     * {@link #pendingClosesAt} and {@link #pendingClosesAtRequestedAt}
     * (US-9477, rule D20).
     *
     * @param newClosesAt the requested new closing deadline, must be
     *         after current {@link #closesAt}
     * @param now the request timestamp, must not be null
     * @throws IllegalArgumentException if {@code newClosesAt} or {@code now}
     *         is null, or if {@code newClosesAt} is not after {@link #closesAt}
     * @throws IllegalStateException if status is not {@link GoalStatus#OPEN}
     *         or if an extension is already pending
     */
    public void requestClosesAtExtension(LocalDateTime newClosesAt, LocalDateTime now) {
        if (newClosesAt == null) {
            throw new IllegalArgumentException("newClosesAt must not be null");
        }
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        if (this.status != GoalStatus.OPEN) {
            throw new IllegalStateException("Only OPEN goals can request a closes_at extension");
        }
        if (this.pendingClosesAt != null) {
            throw new IllegalStateException("Goal already has a pending closes_at extension");
        }
        if (this.closesAt != null && !newClosesAt.isAfter(this.closesAt)) {
            throw new IllegalArgumentException("newClosesAt must be after current closesAt");
        }
        this.pendingClosesAt = newClosesAt.truncatedTo(ChronoUnit.MICROS);
        this.pendingClosesAtRequestedAt = now.truncatedTo(ChronoUnit.MICROS);
        this.updatedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Applies the pending closing deadline extension, promoting
     * {@link #pendingClosesAt} to {@link #closesAt} and clearing the pending
     * fields (US-9477, rule D20). The promotion goes through
     * {@link #rescheduleClosesAt(LocalDateTime)}, so an extension of an
     * {@link GoalStatus#OPEN} goal resets {@link #closingSoonNotifiedAt}
     * and the closing-soon notice is sent again before the new deadline
     * (US-9479 T03).
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void applyPendingClosesAt() {
        if (this.pendingClosesAt != null) {
            rescheduleClosesAt(this.pendingClosesAt);
            this.pendingClosesAt = null;
            this.pendingClosesAtRequestedAt = null;
            this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        }
    }

    /**
     * Discards the pending closing deadline extension and clears the pending
     * fields without altering {@link #closesAt} (US-9477, rule D20).
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void discardPendingClosesAt() {
        this.pendingClosesAt = null;
        this.pendingClosesAtRequestedAt = null;
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Commits a pledged coin amount to this goal, incrementing
     * {@link #committedAmount}.
     *
     * @param amount coin amount to commit, must be non-null and > 0
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         zero, or causes committedAmount to exceed targetAmount
     */
    public void commit(BigDecimal amount) {
        requirePositiveAmount("Commit amount", amount);
        BigDecimal normalized = normalizeAmount(amount);
        BigDecimal current = this.committedAmount != null
                ? this.committedAmount : BigDecimal.ZERO;
        BigDecimal updated = current.add(normalized);
        if (this.targetAmount != null && updated.compareTo(this.targetAmount) > 0) {
            throw new IllegalArgumentException(String.format(
                    "committedAmount (%s) cannot exceed targetAmount (%s)",
                    updated, this.targetAmount));
        }
        this.committedAmount = updated;
    }

    /**
     * Uncommits an unconfirmed pledged coin amount, decrementing
     * {@link #committedAmount}.
     *
     * @param amount coin amount to uncommit, must be non-null and > 0
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         zero, or causes committedAmount to fall below confirmedAmount
     */
    public void uncommit(BigDecimal amount) {
        requirePositiveAmount("Uncommit amount", amount);
        BigDecimal normalized = normalizeAmount(amount);
        BigDecimal current = this.committedAmount != null
                ? this.committedAmount : BigDecimal.ZERO;
        BigDecimal confirmed = this.confirmedAmount != null
                ? this.confirmedAmount : BigDecimal.ZERO;
        BigDecimal updated = current.subtract(normalized);
        if (updated.compareTo(confirmed) < 0) {
            throw new IllegalArgumentException(String.format(
                    "committedAmount (%s) cannot be less than confirmedAmount (%s)",
                    updated, confirmed));
        }
        this.committedAmount = updated;
    }

    /**
     * Confirms a granted hold amount, incrementing {@link #confirmedAmount}
     * and optionally incrementing {@link #contributorsCount} when this is the
     * student's first contribution.
     *
     * @param amount coin amount to confirm, must be non-null and > 0
     * @param isFirstOfStudent true if this is student's first contribution
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         zero, or causes confirmedAmount to exceed committedAmount
     */
    public void confirm(BigDecimal amount, boolean isFirstOfStudent) {
        requirePositiveAmount("Confirm amount", amount);
        BigDecimal normalized = normalizeAmount(amount);
        BigDecimal currentConfirmed = this.confirmedAmount != null
                ? this.confirmedAmount : BigDecimal.ZERO;
        BigDecimal currentCommitted = this.committedAmount != null
                ? this.committedAmount : BigDecimal.ZERO;
        BigDecimal updatedConfirmed = currentConfirmed.add(normalized);
        if (updatedConfirmed.compareTo(currentCommitted) > 0) {
            throw new IllegalArgumentException(String.format(
                    "confirmedAmount (%s) cannot exceed committedAmount (%s)",
                    updatedConfirmed, currentCommitted));
        }
        this.confirmedAmount = updatedConfirmed;
        if (isFirstOfStudent) {
            this.contributorsCount = (this.contributorsCount != null
                    ? this.contributorsCount : 0) + 1;
        }
    }

    /**
     * Unconfirms a cancelled hold amount, decrementing
     * {@link #confirmedAmount} and optionally decrementing
     * {@link #contributorsCount} when this was the student's last contribution.
     *
     * <p>Note: This method only decrements {@link #confirmedAmount}. If the
     * pledged amount is also to be returned from {@link #committedAmount}
     * (e.g. when fully rolling back a confirmed contribution), call
     * {@link #uncommit(BigDecimal)} or use
     * {@link #releaseContribution(BigDecimal, boolean)}.</p>
     *
     * @param amount coin amount to unconfirm, must be non-null and > 0
     * @param wasLastOfStudent true if this was student's last contribution
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         zero, causes confirmedAmount to fall below 0, or causes
     *         contributorsCount to fall below 0
     */
    public void unconfirm(BigDecimal amount, boolean wasLastOfStudent) {
        requirePositiveAmount("Unconfirm amount", amount);
        BigDecimal normalized = normalizeAmount(amount);
        BigDecimal currentConfirmed = this.confirmedAmount != null
                ? this.confirmedAmount : BigDecimal.ZERO;
        BigDecimal updatedConfirmed = currentConfirmed.subtract(normalized);
        if (updatedConfirmed.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(String.format(
                    "confirmedAmount (%s) cannot be negative", updatedConfirmed));
        }
        if (wasLastOfStudent) {
            int currentCount = this.contributorsCount != null
                    ? this.contributorsCount : 0;
            if (currentCount <= 0) {
                throw new IllegalArgumentException("contributorsCount cannot go below 0");
            }
            this.contributorsCount = currentCount - 1;
        }
        this.confirmedAmount = updatedConfirmed;
    }

    /**
     * Releases a contribution completely by decrementing both
     * {@link #confirmedAmount} and {@link #committedAmount}, optionally
     * decrementing {@link #contributorsCount} when this was the student's last
     * contribution.
     *
     * @param amount coin amount to release, must be non-null and > 0
     * @param wasLastOfStudent true if this was student's last contribution
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         zero, or causes counters/amounts to fall below zero
     */
    public void releaseContribution(BigDecimal amount, boolean wasLastOfStudent) {
        requirePositiveAmount("Release amount", amount);
        BigDecimal normalized = normalizeAmount(amount);
        BigDecimal currentConfirmed = this.confirmedAmount != null
                ? this.confirmedAmount : BigDecimal.ZERO;
        BigDecimal currentCommitted = this.committedAmount != null
                ? this.committedAmount : BigDecimal.ZERO;
        BigDecimal updatedConfirmed = currentConfirmed.subtract(normalized);
        BigDecimal updatedCommitted = currentCommitted.subtract(normalized);
        if (updatedConfirmed.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(String.format(
                    "confirmedAmount (%s) cannot be negative", updatedConfirmed));
        }
        if (updatedCommitted.compareTo(updatedConfirmed) < 0) {
            throw new IllegalArgumentException(String.format(
                    "committedAmount (%s) cannot be less than confirmedAmount (%s)",
                    updatedCommitted, updatedConfirmed));
        }
        int updatedCount = this.contributorsCount != null ? this.contributorsCount : 0;
        if (wasLastOfStudent) {
            if (updatedCount <= 0) {
                throw new IllegalArgumentException("contributorsCount cannot go below 0");
            }
            updatedCount--;
        }
        this.confirmedAmount = updatedConfirmed;
        this.committedAmount = updatedCommitted;
        if (wasLastOfStudent) {
            this.contributorsCount = updatedCount;
        }
    }

    /**
     * Updates {@link #confirmedAmount}, {@link #committedAmount}, and
     * {@link #targetAmount} atomically after verifying the CA5 invariant
     * {@code 0 <= confirmed <= committed <= target}. Leaves all three fields
     * unchanged if the invariant is violated.
     *
     * @param confirmed new confirmed coin amount, must be {@code >= 0}
     * @param committed new committed coin amount, must be {@code >= confirmed}
     * @param target new target coin amount, must be {@code >= committed}
     * @throws IllegalArgumentException when any argument is null, negative, or
     *         violates {@code 0 <= confirmed <= committed <= target}
     */
    public void updateAmounts(BigDecimal confirmed, BigDecimal committed, BigDecimal target) {
        verifyAmountTriplet(confirmed, committed, target);
        this.confirmedAmount = normalizeAmount(confirmed);
        this.committedAmount = normalizeAmount(committed);
        this.targetAmount = normalizeAmount(target);
    }

    /**
     * Sets {@link #targetAmount}, enforcing non-negativity and
     * {@code committedAmount <= targetAmount} (and {@code confirmedAmount <=
     * targetAmount}) when sibling amounts are already set (CA5).
     *
     * @param target new target amount, must not be negative
     * @throws IllegalArgumentException when {@code target} is null, negative,
     *         or below existing committed/confirmed amounts
     */
    public void setTargetAmount(BigDecimal target) {
        requireNonNegative("targetAmount", target);
        BigDecimal normalized = normalizeAmount(target);
        if (this.committedAmount != null && normalized.compareTo(this.committedAmount) < 0) {
            throw new IllegalArgumentException(String.format(
                    "targetAmount (%s) cannot be less than committedAmount (%s)",
                    normalized, this.committedAmount));
        }
        if (this.confirmedAmount != null && normalized.compareTo(this.confirmedAmount) < 0) {
            throw new IllegalArgumentException(String.format(
                    "targetAmount (%s) cannot be less than confirmedAmount (%s)",
                    normalized, this.confirmedAmount));
        }
        this.targetAmount = normalized;
    }

    /**
     * Sets {@link #committedAmount}, enforcing non-negativity and
     * {@code confirmedAmount <= committedAmount <= targetAmount} against
     * already-populated sibling amounts (CA5).
     *
     * @param committed new committed amount, must not be negative
     * @throws IllegalArgumentException when {@code committed} is null,
     *         negative, below {@link #confirmedAmount}, or above
     *         {@link #targetAmount}
     */
    public void setCommittedAmount(BigDecimal committed) {
        requireNonNegative("committedAmount", committed);
        BigDecimal normalized = normalizeAmount(committed);
        if (this.confirmedAmount != null && normalized.compareTo(this.confirmedAmount) < 0) {
            throw new IllegalArgumentException(String.format(
                    "committedAmount (%s) cannot be less than confirmedAmount (%s)",
                    normalized, this.confirmedAmount));
        }
        if (this.targetAmount != null && normalized.compareTo(this.targetAmount) > 0) {
            throw new IllegalArgumentException(String.format(
                    "committedAmount (%s) cannot exceed targetAmount (%s)",
                    normalized, this.targetAmount));
        }
        this.committedAmount = normalized;
    }

    /**
     * Sets {@link #confirmedAmount}, enforcing non-negativity and
     * {@code confirmedAmount <= committedAmount} (and {@code <= targetAmount})
     * against already-populated sibling amounts (CA5).
     *
     * @param confirmed new confirmed amount, must not be negative
     * @throws IllegalArgumentException when {@code confirmed} is null,
     *         negative, or exceeds {@link #committedAmount} or
     *         {@link #targetAmount}
     */
    public void setConfirmedAmount(BigDecimal confirmed) {
        requireNonNegative("confirmedAmount", confirmed);
        BigDecimal normalized = normalizeAmount(confirmed);
        if (this.committedAmount != null && normalized.compareTo(this.committedAmount) > 0) {
            throw new IllegalArgumentException(String.format(
                    "confirmedAmount (%s) cannot exceed committedAmount (%s)",
                    normalized, this.committedAmount));
        }
        if (this.targetAmount != null && normalized.compareTo(this.targetAmount) > 0) {
            throw new IllegalArgumentException(String.format(
                    "confirmedAmount (%s) cannot exceed targetAmount (%s)",
                    normalized, this.targetAmount));
        }
        this.confirmedAmount = normalized;
    }

    /**
     * Sets {@link #contributorsCount}, rejecting negative values (CA5).
     *
     * @param count new contributor count, must not be negative
     * @throws IllegalArgumentException when {@code count} is null or negative
     */
    public void setContributorsCount(Integer count) {
        if (count == null || count < 0) {
            throw new IllegalArgumentException("contributorsCount must be non-null and >= 0");
        }
        this.contributorsCount = count;
    }

    /**
     * Sets {@link #minContribution}, rejecting negative values when present
     * (CA5).
     *
     * @param min new minimum contribution, or {@code null}
     * @throws IllegalArgumentException when {@code min} is negative
     */
    public void setMinContribution(BigDecimal min) {
        requireOptionalNonNegative("minContribution", min);
        this.minContribution = normalizeAmount(min);
    }

    /**
     * Sets {@link #maxPerStudent}, rejecting negative values when present
     * (CA5).
     *
     * @param max new maximum per student, or {@code null}
     * @throws IllegalArgumentException when {@code max} is negative
     */
    public void setMaxPerStudent(BigDecimal max) {
        requireOptionalNonNegative("maxPerStudent", max);
        this.maxPerStudent = normalizeAmount(max);
    }

    /**
     * Sets {@link #fixedAmount}, rejecting negative values when present (CA5).
     *
     * @param fixed new fixed quota amount, or {@code null}
     * @throws IllegalArgumentException when {@code fixed} is negative
     */
    public void setFixedAmount(BigDecimal fixed) {
        requireOptionalNonNegative("fixedAmount", fixed);
        this.fixedAmount = normalizeAmount(fixed);
    }

    /**
     * Validates all amount and counter invariants on this goal (CA5):
     * {@code 0 <= confirmedAmount <= committedAmount <= targetAmount}, and all
     * optional mode amounts and {@link #contributorsCount} are {@code >= 0}.
     *
     * @throws IllegalArgumentException when any amount invariant is violated
     */
    public void validateAmountInvariants() {
        verifyAmountTriplet(this.confirmedAmount, this.committedAmount, this.targetAmount);
        if (this.contributorsCount != null && this.contributorsCount < 0) {
            throw new IllegalArgumentException("contributorsCount must not be negative");
        }
        requireOptionalNonNegative("minContribution", this.minContribution);
        requireOptionalNonNegative("maxPerStudent", this.maxPerStudent);
        requireOptionalNonNegative("fixedAmount", this.fixedAmount);
    }

    /**
     * Returns the external order identifier string expected by Accounting
     * (D19: {@code order_id = goal_ref}). Requires {@link #goalRef} to be present.
     *
     * @return external order identifier string for Accounting integrations
     * @throws IllegalStateException when {@link #goalRef} is null
     */
    public String bankOrderId() {
        if (goalRef == null) {
            throw new IllegalStateException("goalRef must not be null");
        }
        return goalRef.toString();
    }

    /**
     * Normalizes an amount to {@link #PRICE_SCALE} with HALF_UP rounding.
     *
     * @param amount the amount to normalize, may be {@code null}
     * @return the normalized amount, or {@code null} when {@code amount} is
     *         {@code null}
     */
    public static BigDecimal normalizeAmount(BigDecimal amount) {
        return amount == null ? null : amount.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Lifecycle callback before insertion: initializes audit timestamps
     * (truncated to microsecond precision), {@link #deleted}, {@link #goalRef},
     * default status ({@link GoalStatus#DRAFT}), published timestamp if
     * {@link GoalStatus#OPEN}, amount/contributor counters, default failure
     * policy, and validates amount invariants when {@link #targetAmount} is set.
     */
    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.deleted == null) {
            this.deleted = Boolean.FALSE;
        }
        if (this.cancelPending == null) {
            this.cancelPending = Boolean.FALSE;
        }
        if (this.goalRef == null) {
            this.goalRef = UUID.randomUUID();
        }
        if (this.status == null) {
            this.status = GoalStatus.DRAFT;
        }
        if (this.status == GoalStatus.OPEN && this.publishedAt == null) {
            this.publishedAt = now;
        }
        initDefaultCountersAndPolicy();
        normalizeAmountScales();
        if (this.targetAmount != null) {
            validateAmountInvariants();
        }
    }

    /**
     * Lifecycle callback before update: updates {@link #updatedAt} (truncated
     * to microsecond precision) and validates amount invariants when
     * {@link #targetAmount} is present.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        normalizeAmountScales();
        if (this.targetAmount != null) {
            validateAmountInvariants();
        }
    }

    /**
     * Normalizes all present amount fields to {@link #PRICE_SCALE}.
     */
    private void normalizeAmountScales() {
        this.targetAmount = normalizeAmount(this.targetAmount);
        this.committedAmount = normalizeAmount(this.committedAmount);
        this.confirmedAmount = normalizeAmount(this.confirmedAmount);
        this.minContribution = normalizeAmount(this.minContribution);
        this.maxPerStudent = normalizeAmount(this.maxPerStudent);
        this.fixedAmount = normalizeAmount(this.fixedAmount);
    }

    /**
     * Initializes zero defaults for counters and
     * {@link GoalFailurePolicy#REFUND} when unset before persistence.
     */
    private void initDefaultCountersAndPolicy() {
        if (this.committedAmount == null) {
            this.committedAmount = normalizeAmount(BigDecimal.ZERO);
        }
        if (this.confirmedAmount == null) {
            this.confirmedAmount = normalizeAmount(BigDecimal.ZERO);
        }
        if (this.contributorsCount == null) {
            this.contributorsCount = 0;
        }
        if (this.onFailure == null) {
            this.onFailure = GoalFailurePolicy.REFUND;
        }
    }

    /**
     * Verifies {@code 0 <= confirmed <= committed <= target}.
     *
     * @param confirmed confirmed amount
     * @param committed committed amount
     * @param target target amount
     * @throws IllegalArgumentException if any value is null, negative, or out
     *         of order
     */
    private static void verifyAmountTriplet(
            BigDecimal confirmed, BigDecimal committed, BigDecimal target) {
        requireNonNegative("confirmedAmount", confirmed);
        requireNonNegative("committedAmount", committed);
        requireNonNegative("targetAmount", target);
        if (confirmed.compareTo(committed) > 0 || committed.compareTo(target) > 0) {
            throw new IllegalArgumentException(String.format(
                    "Invalid goal amounts: expected 0 <= confirmed (%s) <= committed (%s) <= target (%s)",
                    confirmed, committed, target));
        }
    }

    /**
     * Verifies that a required amount is non-null and {@code >= 0}.
     *
     * @param fieldName name of the field for error reporting
     * @param value value to check
     * @throws IllegalArgumentException when {@code value} is null or negative
     */
    private static void requireNonNegative(String fieldName, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + " must be non-null and >= 0");
        }
    }

    /**
     * Verifies that an optional amount is {@code >= 0} when non-null.
     *
     * @param fieldName name of the field for error reporting
     * @param value optional value to check
     * @throws IllegalArgumentException when {@code value} is negative
     */
    private static void requireOptionalNonNegative(String fieldName, BigDecimal value) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative");
        }
    }

    /**
     * Verifies that an amount is non-null and {@code > 0}.
     *
     * @param fieldName name of the field for error reporting
     * @param value value to check
     * @throws IllegalArgumentException when {@code value} is null, negative,
     *         or zero
     */
    private static void requirePositiveAmount(String fieldName, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(fieldName + " must be non-null and > 0");
        }
    }
}
