package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalContributionStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.UUID;
import java.time.temporal.ChronoUnit;

/**
 * Entity representing a student's cumulative contribution row
 * ({@code goal_contribution}) for a collective goal (US-9464, sections 4.2
 * and 8.1, Taiga task #9486).
 *
 * <p>At most one row exists per {@code (goal_id, student_id)} pair (CA3).
 * A single row tracks cumulative confirmed and pending coin amounts using
 * 12-digit, 2-decimal {@link BigDecimal} values. State mutations are guarded
 * by explicit domain methods reflecting the section 4.2 state tables.</p>
 */
@Entity
@Table(name = "goal_contribution",
       uniqueConstraints = {
               @UniqueConstraint(
                       name = GoalContributionEntity.GOAL_STUDENT_CONSTRAINT,
                       columnNames = {"goal_id", "student_id"})
       },
       indexes = {
               @Index(name = GoalContributionEntity.HOLD_ID_INDEX,
                      columnList = "hold_id")
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoalContributionEntity {

    /**
     * Column length for the student identifier, matching {@link OrderEntity}.
     */
    public static final int STUDENT_ID_LENGTH = 100;

    /**
     * Column length for the Accounting hold identifier, matching
     * {@link OrderEntity#CORRELATION_ID_LENGTH}.
     */
    public static final int CORRELATION_ID_LENGTH = 100;

    /**
     * Column length for the stored Accounting rejection reason of an increase.
     */
    public static final int REJECTION_REASON_LENGTH = 100;

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Name of the composite unique constraint on {@code (goal_id, student_id)}
     * (CA3).
     */
    public static final String GOAL_STUDENT_CONSTRAINT =
            "uk_goal_contribution_goal_student";

    /**
     * Name of the database index on {@code hold_id} (CA3).
     */
    public static final String HOLD_ID_INDEX = "idx_goal_contribution_hold_id";

    /**
     * Decimal precision for contribution coin amounts, mirroring
     * {@link OrderEntity#PRICE_PRECISION}.
     */
    public static final int PRICE_PRECISION = OrderEntity.PRICE_PRECISION;

    /**
     * Decimal scale for contribution coin amounts, mirroring
     * {@link OrderEntity#PRICE_SCALE}.
     */
    public static final int PRICE_SCALE = OrderEntity.PRICE_SCALE;

    /**
     * Unique primary key for the contribution row.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the contribution: the one of its goal. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Identifier of the collective goal ({@code goal.id}) to which this
     * contribution belongs. Represents a logical foreign key to
     * {@code goal(id)}; the physical database foreign key constraint is
     * declared in the DDL migration script (T05) rather than as a JPA
     * association to keep entity models decoupled.
     */
    @Column(name = "goal_id", nullable = false)
    private Long goalId;

    /**
     * Identifier of the contributing student.
     */
    @Column(name = "student_id", nullable = false, length = STUDENT_ID_LENGTH)
    private String studentId;

    /**
     * Accounting-issued hold identifier. Nullable until the first hold is
     * created; indexed via {@link #HOLD_ID_INDEX} for fast lookup on
     * asynchronous hold release or expiration events (section 5.1, CA3).
     */
    @Column(name = "hold_id", length = CORRELATION_ID_LENGTH)
    private String holdId;

    /**
     * Cumulative coin amount already confirmed in an active Accounting hold
     * ({@code >= 0}, CA5). Mutated exclusively via domain methods.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "confirmed_amount",
            nullable = false,
            precision = PRICE_PRECISION,
            scale = PRICE_SCALE)
    private BigDecimal confirmedAmount;

    /**
     * Coin amount currently in-flight awaiting Accounting confirmation for an
     * initial hold or a hold increase ({@code >= 0}, CA5). Mutated
     * exclusively via domain methods.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "pending_amount",
            nullable = false,
            precision = PRICE_PRECISION,
            scale = PRICE_SCALE)
    private BigDecimal pendingAmount;

    /**
     * Current contribution lifecycle state. Mutated only via guarded domain
     * methods; the low-level transition helper is private.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private GoalContributionStatus status;

    /**
     * Current reward item delivery state. Initialized by the caller via the
     * builder (using {@link #initialItemStatusFor(GoalBenefitType)}) and
     * mutated only via guarded domain methods.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "item_status", nullable = false, length = ENUM_LENGTH)
    private GoalItemDeliveryStatus itemStatus;

    /**
     * Timestamp when the reward item credit was requested from Users service.
     * Populated when transitioning from {@code PENDING} to
     * {@code ITEM_REQUESTED} via {@link #markItemRequested(LocalDateTime)}.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "item_requested_at")
    private LocalDateTime itemRequestedAt;

    /**
     * Coin amount of the last increase Accounting rejected, kept so the student
     * can see that a top-up failed (issue #376). {@code null} when none was
     * rejected or a newer increase was requested since.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "last_rejected_increase_amount", precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal lastRejectedIncreaseAmount;

    /**
     * Accounting's rejection reason of the last rejected increase, truncated to
     * {@link #REJECTION_REASON_LENGTH}. May be {@code null} when Accounting sent none.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "last_rejected_increase_reason", length = REJECTION_REASON_LENGTH)
    private String lastRejectedIncreaseReason;

    /**
     * Timestamp of the last rejected increase.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "last_rejected_increase_at")
    private LocalDateTime lastRejectedIncreaseAt;

    /**
     * Optimistic-locking version preventing lost updates across concurrent
     * saga replies and student actions.
     */
    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Timestamp when the contribution row was created.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the contribution row was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Resolves the initial {@link GoalItemDeliveryStatus} corresponding to a
     * goal's {@link GoalBenefitType} (CA2):
     * {@link GoalItemDeliveryStatus#PENDING} for
     * {@link GoalBenefitType#ITEM}, and
     * {@link GoalItemDeliveryStatus#NOT_APPLICABLE} for
     * {@link GoalBenefitType#EXTERNAL}.
     *
     * @param benefitType benefit type of the parent goal, must not be null
     * @return initial item delivery status for the contribution
     * @throws IllegalArgumentException when {@code benefitType} is null
     */
    public static GoalItemDeliveryStatus initialItemStatusFor(
            GoalBenefitType benefitType) {
        if (benefitType == null) {
            throw new IllegalArgumentException("benefitType must not be null");
        }
        return benefitType == GoalBenefitType.ITEM
                ? GoalItemDeliveryStatus.PENDING
                : GoalItemDeliveryStatus.NOT_APPLICABLE;
    }

    /**
     * Moves the contribution to the given state, enforcing the canonical
     * {@link GoalContributionStatus} transition table (US-9464 CA2).
     *
     * @param target destination contribution state
     * @throws IllegalGoalContributionStateTransitionException when the
     *         transition is not allowed
     */
    private void transitionTo(GoalContributionStatus target) {
        if (this.status == null || !this.status.canTransitionTo(target)) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, target);
        }
        this.status = target;
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Moves the reward item delivery state to the given target, enforcing the
     * canonical {@link GoalItemDeliveryStatus} transition table (US-9464 CA2).
     *
     * @param target destination item delivery state
     * @throws IllegalGoalContributionStateTransitionException when the
     *         transition is not allowed
     */
    private void transitionItemStatusTo(GoalItemDeliveryStatus target) {
        if (this.itemStatus == null
                || !this.itemStatus.canTransitionTo(target)) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.itemStatus, target);
        }
        this.itemStatus = target;
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Requests an initial hold for a new contribution row or retries on an
     * existing row after a {@link GoalContributionStatus#REJECTED} outcome
     * (US-9464 section 4.2, Task #9486).
     *
     * @param amount coin amount to hold, must be non-null and {@code > 0}
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         or zero
     * @throws IllegalGoalContributionStateTransitionException when the current
     *         {@link #status} is neither {@code null} nor {@code REJECTED}
     */
    public void requestHold(BigDecimal amount) {
        requirePositiveAmount("amount", amount);
        if (this.status == null) {
            this.status = GoalContributionStatus.HOLD_REQUESTED;
        } else if (this.status == GoalContributionStatus.REJECTED) {
            transitionTo(GoalContributionStatus.HOLD_REQUESTED);
        } else {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.HOLD_REQUESTED);
        }
        this.confirmedAmount = normalizeAmount(BigDecimal.ZERO);
        this.pendingAmount = normalizeAmount(amount);
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Requests an additional coin amount to increase an existing confirmed hold
     * (section 4.2). Only allowed from {@link GoalContributionStatus#HELD}.
     *
     * @param amount incremental coin amount, must be non-null and {@code > 0}
     * @throws IllegalArgumentException when {@code amount} is null, negative,
     *         or zero
     * @throws IllegalGoalContributionStateTransitionException when current
     *         {@link #status} is not {@link GoalContributionStatus#HELD}
     */
    public void requestIncrease(BigDecimal amount) {
        requirePositiveAmount("amount", amount);
        if (this.status != GoalContributionStatus.HELD) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.INCREASE_REQUESTED);
        }
        transitionTo(GoalContributionStatus.INCREASE_REQUESTED);
        this.pendingAmount = normalizeAmount(amount);
        clearLastRejectedIncrease();
    }

    /**
     * Applies confirmation of an initial hold or hold increase from Accounting
     * (section 4.2). Transitions from {@code HOLD_REQUESTED} or
     * {@code INCREASE_REQUESTED} to {@code HELD}, stores the {@code holdId},
     * updates {@link #confirmedAmount} to {@code newTotal}, and resets
     * {@link #pendingAmount} to {@code 0}.
     *
     * @param newHoldId Accounting hold identifier, must not be null or blank
     * @param newTotal new cumulative confirmed coin amount, must match previous
     *        confirmed plus pending amount
     * @throws IllegalArgumentException when parameters are invalid or
     *         {@code newTotal} does not match previous confirmed plus pending
     * @throws IllegalGoalContributionStateTransitionException when current
     *         status is neither {@code HOLD_REQUESTED} nor
     *         {@code INCREASE_REQUESTED}
     */
    public void applyHeld(String newHoldId, BigDecimal newTotal) {
        if (newHoldId == null || newHoldId.isBlank()) {
            throw new IllegalArgumentException(
                    "holdId must not be null or blank");
        }
        requirePositiveAmount("newTotal", newTotal);
        if (this.status != GoalContributionStatus.HOLD_REQUESTED
                && this.status != GoalContributionStatus.INCREASE_REQUESTED) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.HELD);
        }
        if (this.status == GoalContributionStatus.INCREASE_REQUESTED
                && this.holdId != null && !this.holdId.equals(newHoldId)) {
            throw new IllegalArgumentException(String.format(
                    "holdId mismatch on increase: expected '%s' but received '%s'",
                    this.holdId, newHoldId));
        }
        BigDecimal currentConfirmed = this.confirmedAmount != null
                ? this.confirmedAmount : BigDecimal.ZERO;
        BigDecimal currentPending = this.pendingAmount != null
                ? this.pendingAmount : BigDecimal.ZERO;
        BigDecimal expectedTotal = currentConfirmed.add(currentPending);
        if (newTotal.compareTo(expectedTotal) != 0) {
            throw new IllegalArgumentException(String.format(
                    "newTotal (%s) does not match expected total (%s) from "
                            + "confirmed (%s) + pending (%s)",
                    newTotal, expectedTotal, currentConfirmed, currentPending));
        }
        transitionTo(GoalContributionStatus.HELD);
        this.holdId = newHoldId;
        this.confirmedAmount = normalizeAmount(newTotal);
        this.pendingAmount = normalizeAmount(BigDecimal.ZERO);
    }

    /**
     * Applies a rejection from Accounting (section 4.2). If the contribution
     * was in {@code HOLD_REQUESTED}, transitions to {@code REJECTED} and resets
     * pending to {@code 0}. If it was in {@code INCREASE_REQUESTED}, transitions
     * back to {@code HELD}, resetting pending to {@code 0} while keeping the
     * existing confirmed total intact.
     *
     * @throws IllegalGoalContributionStateTransitionException when current
     *         status is neither {@code HOLD_REQUESTED} nor
     *         {@code INCREASE_REQUESTED}
     */
    public void applyRejected() {
        applyRejected(null);
    }

    /**
     * Same as {@link #applyRejected()}, and for a rejected increase also records
     * the rejected increment, the {@code reason} and the time as the last
     * rejected increase (issue #376). A rejected first hold records nothing: it
     * ends as {@code REJECTED}, which is already visible.
     *
     * @param reason Accounting's rejection code, may be {@code null}; truncated
     *        to {@link #REJECTION_REASON_LENGTH}
     * @throws IllegalGoalContributionStateTransitionException when current
     *         status is neither {@code HOLD_REQUESTED} nor
     *         {@code INCREASE_REQUESTED}
     */
    public void applyRejected(String reason) {
        if (this.status == GoalContributionStatus.HOLD_REQUESTED) {
            transitionTo(GoalContributionStatus.REJECTED);
            this.pendingAmount = normalizeAmount(BigDecimal.ZERO);
            this.confirmedAmount = normalizeAmount(BigDecimal.ZERO);
        } else if (this.status == GoalContributionStatus.INCREASE_REQUESTED) {
            BigDecimal rejected = this.pendingAmount;
            transitionTo(GoalContributionStatus.HELD);
            this.pendingAmount = normalizeAmount(BigDecimal.ZERO);
            this.lastRejectedIncreaseAmount = rejected;
            this.lastRejectedIncreaseReason = reason != null && reason.length() > REJECTION_REASON_LENGTH
                    ? reason.substring(0, REJECTION_REASON_LENGTH) : reason;
            this.lastRejectedIncreaseAt = this.updatedAt;
        } else {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.REJECTED);
        }
    }

    /**
     * Drops the last rejected increase so a stale rejection does not outlive a
     * newer request.
     */
    @SuppressWarnings("PMD.NullAssignment")
    private void clearLastRejectedIncrease() {
        this.lastRejectedIncreaseAmount = null;
        this.lastRejectedIncreaseReason = null;
        this.lastRejectedIncreaseAt = null;
    }

    /**
     * Marks the held contribution as successfully charged (settled) upon
     * goal completion (section 4.2). Transitions {@code HELD -> CHARGED}.
     *
     * @throws IllegalGoalContributionStateTransitionException when current
     *         status is not {@link GoalContributionStatus#HELD}
     */
    public void markCharged() {
        if (this.status != GoalContributionStatus.HELD) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.CHARGED);
        }
        transitionTo(GoalContributionStatus.CHARGED);
    }

    /**
     * Marks the held contribution as released back to the student upon goal
     * failure or forfeiture (section 4.2). Transitions {@code HELD -> RELEASED}.
     *
     * @throws IllegalGoalContributionStateTransitionException when current
     *         status is not {@link GoalContributionStatus#HELD}
     */
    public void markReleased() {
        if (this.status != GoalContributionStatus.HELD) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.RELEASED);
        }
        transitionTo(GoalContributionStatus.RELEASED);
    }

    /**
     * Marks the reward item delivery as requested from Users service (CA2).
     * Transitions {@code PENDING -> ITEM_REQUESTED} and records
     * {@link #itemRequestedAt}.
     *
     * @param now timestamp when the request was dispatched, must not be null
     * @throws IllegalArgumentException when {@code now} is null
     * @throws IllegalGoalContributionStateTransitionException when current
     *         item status is not {@link GoalItemDeliveryStatus#PENDING}
     */
    public void markItemRequested(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        if (this.status != GoalContributionStatus.CHARGED) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.status, GoalContributionStatus.CHARGED);
        }
        if (this.itemStatus != GoalItemDeliveryStatus.PENDING) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.itemStatus, GoalItemDeliveryStatus.ITEM_REQUESTED);
        }
        transitionItemStatusTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        this.itemRequestedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Marks the reward item as credited to the student (CA2). Transitions
     * {@code ITEM_REQUESTED -> ITEM_CREDITED}, or {@code ITEM_FAILED ->
     * ITEM_CREDITED} for a credit that arrives after the failure (US-9474 T04).
     *
     * @throws IllegalGoalContributionStateTransitionException when current
     *         item status is neither {@link GoalItemDeliveryStatus#ITEM_REQUESTED}
     *         nor {@link GoalItemDeliveryStatus#ITEM_FAILED}
     */
    public void markItemCredited() {
        transitionItemStatusTo(GoalItemDeliveryStatus.ITEM_CREDITED);
    }

    /**
     * Marks the reward item credit as failed (CA2). Transitions
     * {@code ITEM_REQUESTED -> ITEM_FAILED}.
     *
     * @throws IllegalGoalContributionStateTransitionException when current
     *         item status is not {@link GoalItemDeliveryStatus#ITEM_REQUESTED}
     */
    public void markItemFailed() {
        if (this.itemStatus != GoalItemDeliveryStatus.ITEM_REQUESTED) {
            throw new IllegalGoalContributionStateTransitionException(
                    this.itemStatus, GoalItemDeliveryStatus.ITEM_FAILED);
        }
        transitionItemStatusTo(GoalItemDeliveryStatus.ITEM_FAILED);
    }

    /**
     * Validates that {@link #confirmedAmount} and {@link #pendingAmount} are
     * non-null and {@code >= 0} (CA5).
     *
     * @throws IllegalArgumentException when either amount is null or negative
     */
    public void validateAmountInvariants() {
        requireNonNegative("confirmedAmount", this.confirmedAmount);
        requireNonNegative("pendingAmount", this.pendingAmount);
    }

    /**
     * Normalizes a coin amount to {@link #PRICE_SCALE} with HALF_UP rounding.
     *
     * @param amount the amount to normalize, may be {@code null}
     * @return normalized amount, or {@code null} when {@code amount} is null
     */
    public static BigDecimal normalizeAmount(BigDecimal amount) {
        return amount == null ? null
                : amount.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Lifecycle callback before insertion: initializes audit timestamps
     * (truncated to microsecond precision), zero defaults for amounts,
     * normalizes scales, and validates amount invariants. The creator must set
     * {@link #itemStatus} explicitly using {@link #initialItemStatusFor};
     * silently defaulting it could incorrectly mark an ITEM contribution as
     * not applicable.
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
        if (this.confirmedAmount == null) {
            this.confirmedAmount = normalizeAmount(BigDecimal.ZERO);
        }
        if (this.pendingAmount == null) {
            this.pendingAmount = normalizeAmount(BigDecimal.ZERO);
        }
        normalizeAmountScales();
        validateAmountInvariants();
        validateItemStatus();
    }

    /**
     * Lifecycle callback before update: refreshes {@link #updatedAt}
     * (truncated to microsecond precision), normalizes scales, and validates
     * amount invariants.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        normalizeAmountScales();
        validateAmountInvariants();
        validateItemStatus();
    }

    private void validateItemStatus() {
        if (this.itemStatus == null) {
            throw new IllegalArgumentException("itemStatus must be set explicitly");
        }
    }

    /**
     * Normalizes present amount fields to {@link #PRICE_SCALE}.
     */
    private void normalizeAmountScales() {
        this.confirmedAmount = normalizeAmount(this.confirmedAmount);
        this.pendingAmount = normalizeAmount(this.pendingAmount);
    }

    /**
     * Verifies that a required coin amount is non-null and {@code >= 0}.
     *
     * @param fieldName name of the field for error reporting
     * @param value value to check
     * @throws IllegalArgumentException when {@code value} is null or negative
     */
    private static void requireNonNegative(
            String fieldName, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    fieldName + " must be non-null and >= 0");
        }
    }

    /**
     * Verifies that a required coin amount is non-null and {@code > 0}.
     *
     * @param fieldName name of the field for error reporting
     * @param value value to check
     * @throws IllegalArgumentException when {@code value} is null, negative,
     *         or zero
     */
    private static void requirePositiveAmount(
            String fieldName, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    fieldName + " must be non-null and > 0");
        }
    }
}
