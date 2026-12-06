package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostUpdate;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** Auction persistence and lifecycle transitions, closing included. */
@Entity
@Table(name = "auctions",
        uniqueConstraints = @UniqueConstraint(name = "uk_auction_id_organization",
                columnNames = {"id", "organization_id"}),
        indexes = @Index(name = "idx_auction_course_status_end",
                columnList = "organization_id,course_id,status,ends_at,id"))
@Getter
@Setter
@NoArgsConstructor
public class AuctionEntity {

    /** Coin precision shared by auction amounts. */
    private static final int AMOUNT_PRECISION = 19;

    /** Whole coins are represented with the existing two-decimal money scale. */
    private static final int AMOUNT_SCALE = 2;

    /** Stable auction UUID, also the future Accounting order identity. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Setter(AccessLevel.NONE)
    private UUID id;

    /** Organization of the caller who created the auction. Immutable. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Local course identifier denotes the cohort as in the catalog. */
    @Column(name = "course_id", nullable = false, length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String courseId;

    /** Identity of the creator retained for audit. */
    @Column(name = "created_by", nullable = false, length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String createdBy;

    /** Source offer identity without a mutable catalog association. */
    @Column(name = "source_offer_id")
    private Long sourceOfferId;

    /** Defensive immutable delivery values, absent during preparation if needed. */
    @Embedded
    @Setter(AccessLevel.NONE)
    private AuctionItemSnapshot itemSnapshot;

    /** Persisted opening marker survives cancellation and reloading. */
    @Column(name = "snapshot_frozen", nullable = false)
    @Setter(AccessLevel.NONE)
    private boolean snapshotFrozen;

    /** Visible or blind bidding mode. */
    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = CourseCatalogOfferEntity.MODE_ENUM_LENGTH)
    private AuctionMode mode;

    /** Lifecycle state; persisted changes follow the transition table. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private AuctionStatus status;

    /** Scheduled opening, required while SCHEDULED and kept after opening. */
    @Column(name = "scheduled_start_at")
    private LocalDateTime scheduledStartAt;

    /** Actual opening time; optional before opening. */
    @Column(name = "starts_at")
    private LocalDateTime startsAt;

    /** Closing time; optional during preparation. */
    @Column(name = "ends_at")
    private LocalDateTime endsAt;

    /**
     * Moment the closing job ended the bidding of an expired auction
     * (Task-8417); absent until then and for an auction cancelled instead.
     */
    @Column(name = "closed_at")
    @Setter(AccessLevel.NONE)
    private LocalDateTime closedAt;

    /** Requested duration in minutes, kept by a draft before its opening window exists. */
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    /** Optional duration of the final blind phase. */
    @Column(name = "final_phase_minutes")
    private Integer finalPhaseMinutes;

    /** Optional initial minimum bid. */
    @Column(name = "base_amount", precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal baseAmount;

    /** Optional visible-phase increment. */
    @Column(name = "min_increment", precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal minIncrement;

    /**
     * Whether every losing bid pays its full hold at settlement instead of
     * being released (DEC-048); false unless the professor enables it.
     */
    @Column(name = "losing_bids_pay", nullable = false)
    private boolean losingBidsPay;

    /**
     * Whether a student who withdrew a bid may bid again in this auction;
     * false unless the professor enables it, and only meaningful in a blind
     * auction whose losing bids do not pay.
     */
    @Column(name = "allow_rebid_after_withdrawal", nullable = false)
    private boolean allowRebidAfterWithdrawal;

    /**
     * Whether the cohort was archived while the winner charge was in flight
     * (GitHub #357, Task #14266): a failed charge then cancels the auction
     * instead of failing the settlement. False unless the archive marks it.
     */
    @Column(name = "cancel_pending", nullable = false)
    @Setter(AccessLevel.NONE)
    private boolean cancelPending;

    /** Optional winning bid, an {@link AuctionBidEntity} id (DEC-038). */
    @Column(name = "winner_bid_id")
    private Long winnerBidId;

    /** Optional final winning amount. */
    @Column(name = "final_amount", precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal finalAmount;

    /** Optimistic concurrency token managed by JPA. */
    @Version
    @Setter(AccessLevel.NONE)
    private Long version;

    /** Insertion timestamp, immutable after persistence. */
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private LocalDateTime createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    @Setter(AccessLevel.NONE)
    private LocalDateTime updatedAt;

    /** Loaded prize baseline used to guard provider merges as well as setters. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private AuctionItemSnapshot loadedSnapshot;

    /** Loaded origin baseline, independent of mutable entity fields. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private Long loadedSourceOfferId;

    /** Loaded opening marker cannot be overwritten by a detached merge. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean loadedFrozen;

    /** Loaded state baseline, so direct setters and merges cannot skip a transition. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private AuctionStatus loadedStatus;

    /** Loaded bidding rules, immutable once the auction opened. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private Preparation loadedPreparation;

    /**
     * Bidding rules a professor prepares before the opening.
     * @param mode visible or blind bidding, always required
     * @param durationMinutes requested duration, optional in a draft
     * @param finalPhaseMinutes visible final phase, optional in a draft
     * @param minIncrement visible minimum raise, optional
     * @param baseAmount opening price, optional
     * @param losingBidsPay whether the losing bids pay their hold (DEC-048)
     * @param allowRebidAfterWithdrawal whether a withdrawn bidder may bid again
     */
    public record Preparation(AuctionMode mode, Integer durationMinutes, Integer finalPhaseMinutes,
                              BigDecimal minIncrement, BigDecimal baseAmount, boolean losingBidsPay,
                              boolean allowRebidAfterWithdrawal) {
    }

    /**
     * Returns the current bidding rules.
     * @return independent value of the preparation fields
     */
    public Preparation preparation() {
        return new Preparation(mode, durationMinutes, finalPhaseMinutes, minIncrement, baseAmount, losingBidsPay,
                allowRebidAfterWithdrawal);
    }

    /**
     * Replaces the bidding rules, only while the auction is a draft or scheduled.
     * Their validity under the launch rules is checked by the caller.
     * @param values new preparation values
     */
    public void revise(Preparation values) {
        if (values == null || values.mode() == null) {
            throw new IllegalArgumentException("An auction always keeps its bidding mode");
        }
        if (status == null || !status.isBeforeOpening()) {
            throw new IllegalStateException("Only a draft or scheduled auction can be edited, not " + status);
        }
        mode = values.mode();
        durationMinutes = values.durationMinutes();
        finalPhaseMinutes = values.finalPhaseMinutes();
        minIncrement = values.minIncrement();
        baseAmount = values.baseAmount();
        losingBidsPay = values.losingBidsPay();
        allowRebidAfterWithdrawal = values.allowRebidAfterWithdrawal();
    }

    /**
     * Moves the opening of a scheduled auction. Whether the start lies in the
     * future is validated by the caller, which owns the clock.
     * @param startAt new scheduled opening time
     */
    public void reschedule(LocalDateTime startAt) {
        if (startAt == null) {
            throw new IllegalArgumentException("A scheduled auction requires its start time");
        }
        if (status != AuctionStatus.SCHEDULED) {
            throw new IllegalStateException("Only a scheduled auction can be rescheduled, not " + status);
        }
        scheduledStartAt = startAt;
    }

    /**
     * Schedules a draft for a future opening. Whether the start lies in the future is
     * validated by the caller, which owns the clock.
     * @param startAt scheduled opening time
     */
    public void schedule(LocalDateTime startAt) {
        if (startAt == null) {
            throw new IllegalArgumentException("A scheduled auction requires its start time");
        }
        if (status != AuctionStatus.DRAFT) {
            throw new IllegalStateException("Only a draft auction can be scheduled, not " + status);
        }
        transitionTo(AuctionStatus.SCHEDULED);
        scheduledStartAt = startAt;
    }

    /**
     * Closes an expired open auction that has no confirmed bid: it becomes
     * {@link AuctionStatus#MARKED_DESERTED}, a terminal state, and records
     * the closing moment. Whether confirmed bids exist is decided by the
     * caller, which owns the bid persistence.
     * @param now closing moment, from the application clock
     */
    public void closeAsDeserted(LocalDateTime now) {
        close(AuctionStatus.MARKED_DESERTED, now);
    }

    /**
     * Closes an expired open auction that has at least one confirmed bid: it
     * moves to {@link AuctionStatus#EVALUATING_WINNER} and records the closing
     * moment. Whether confirmed bids exist is decided by the caller.
     * @param now closing moment, from the application clock
     */
    public void closeForWinnerEvaluation(LocalDateTime now) {
        close(AuctionStatus.EVALUATING_WINNER, now);
    }

    /**
     * Manually closes an open auction that has no confirmed bid: it becomes
     * {@link AuctionStatus#MARKED_DESERTED} before its scheduled end. The
     * closing moment becomes the real end of the auction.
     * @param now closing moment, from the application clock
     */
    public void closeEarlyAsDeserted(LocalDateTime now) {
        closeEarly(AuctionStatus.MARKED_DESERTED, now);
    }

    /**
     * Manually closes an open auction that has at least one confirmed bid: it
     * moves to {@link AuctionStatus#EVALUATING_WINNER} before its scheduled
     * end. The closing moment becomes the real end of the auction.
     * @param now closing moment, from the application clock
     */
    public void closeEarlyForWinnerEvaluation(LocalDateTime now) {
        closeEarly(AuctionStatus.EVALUATING_WINNER, now);
    }

    /**
     * Ends the bidding of an open auction on staff request. {@code endsAt}
     * keeps the scheduled end (the holds live until it plus their margin and
     * the final phase boundary derives from it); the real closing moment is
     * recorded in {@code closedAt}, and every guard judges the status first.
     * @param target closing state, deserted or winner evaluation
     * @param now closing moment, from the application clock
     */
    private void closeEarly(AuctionStatus target, LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("Closing an auction requires the closing moment");
        }
        if (status != AuctionStatus.OPEN) {
            throw new IllegalStateException("Only an open auction can be closed, not " + status);
        }
        finish(target, now);
    }

    /**
     * Records the winning bid and the final amount of an auction evaluating
     * its winner (Task-8418). It is idempotent: recording the same winner and
     * amount again changes nothing, while a different one is refused, so a
     * stored winner is never replaced. The state does not change: the auction
     * stays in {@link AuctionStatus#EVALUATING_WINNER} until the settlement
     * execution moves it on.
     * @param bidId winning bid, an {@code auction_bids} id
     * @param amount amount of the winning bid, positive
     * @return {@code true} when the winner was stored now, {@code false} when
     *         the same winner was already recorded
     */
    public boolean recordWinner(Long bidId, BigDecimal amount) {
        if (bidId == null || amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("A winner requires its bid and a positive amount");
        }
        if (status != AuctionStatus.EVALUATING_WINNER) {
            throw new IllegalStateException("Only an auction evaluating its winner records one, not " + status);
        }
        if (winnerBidId != null) {
            if (winnerBidId.equals(bidId) && finalAmount != null && finalAmount.compareTo(amount) == 0) {
                return false;
            }
            throw new IllegalStateException("The auction already has a different winner recorded");
        }
        winnerBidId = bidId;
        finalAmount = amount;
        return true;
    }

    /**
     * Ends the bidding of an open auction whose closing time has been
     * reached, leaving it unchanged when any check fails.
     * @param target closing state, deserted or winner evaluation
     * @param now closing moment, from the application clock
     */
    private void close(AuctionStatus target, LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("Closing an auction requires the closing moment");
        }
        if (status != AuctionStatus.OPEN) {
            throw new IllegalStateException("Only an open auction can be closed, not " + status);
        }
        if (endsAt == null || endsAt.isAfter(now)) {
            throw new IllegalStateException("The auction ends at " + endsAt + ", it cannot close at " + now);
        }
        finish(target, now);
    }

    /**
     * Moves the open auction to its closing state and records the closing moment.
     * @param target closing state
     * @param now closing moment
     */
    private void finish(AuctionStatus target, LocalDateTime now) {
        transitionTo(target);
        closedAt = now;
    }

    /**
     * Marks that the cohort was archived while the winner charge is in flight,
     * so a failed charge cancels the auction (GitHub #357, Task #14266).
     *
     * @throws IllegalStateException when the auction is not in
     *     {@link AuctionStatus#CONFIRMING_LEDGER}
     */
    public void markCancelPending() {
        if (status != AuctionStatus.CONFIRMING_LEDGER) {
            throw new IllegalStateException("cancel_pending can only be marked on a CONFIRMING_LEDGER auction, current "
                    + "status: " + status);
        }
        cancelPending = true;
    }

    /**
     * Moves the auction to the given state, enforcing the defined transition table.
     * @param target destination state
     */
    public void transitionTo(AuctionStatus target) {
        if (status == null || !status.canTransitionTo(target)) {
            throw new IllegalStateException("Auction transition " + status + " -> " + target + " is not defined");
        }
        status = target;
    }

    /**
     * Assigns preparation values, refusing changes once the prize is frozen.
     * @param snapshot independent item values, or null before opening
     */
    public void setItemSnapshot(AuctionItemSnapshot snapshot) {
        if ((snapshotFrozen || loadedFrozen) && !Objects.equals(itemSnapshot, snapshot)) {
            throw new IllegalStateException("The opened auction item snapshot is immutable");
        }
        itemSnapshot = copySnapshot(snapshot);
    }

    /** Initializes audit data and freezes an initially opened auction. */
    @PrePersist
    protected void beforeInsert() {
        validateSchedule();
        validateSnapshot();
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    /** Enforces loaded prize integrity and updates the audit timestamp. */
    @PreUpdate
    protected void beforeUpdate() {
        // Only a draft may move its lot between a template and an offer (tpi-market#450).
        if (loadedStatus != AuctionStatus.DRAFT && !Objects.equals(loadedSourceOfferId, sourceOfferId)) {
            throw new IllegalStateException("Auction source offer provenance is immutable once scheduled");
        }
        if (loadedStatus != null && loadedStatus != status && !loadedStatus.canTransitionTo(status)) {
            throw new IllegalStateException("Auction transition " + loadedStatus + " -> " + status
                    + " is not defined");
        }
        if (loadedStatus != null && !loadedStatus.isBeforeOpening() && !samePreparation(loadedPreparation)) {
            throw new IllegalStateException("The bidding rules of a " + loadedStatus + " auction are immutable");
        }
        validateSchedule();
        validateSnapshot();
        updatedAt = LocalDateTime.now();
    }

    /** Retains a comparison baseline after each successful persistence action. */
    @PostLoad
    @PostPersist
    @PostUpdate
    protected void rememberSnapshot() {
        loadedSnapshot = copySnapshot(itemSnapshot);
        loadedSourceOfferId = sourceOfferId;
        loadedFrozen = snapshotFrozen;
        loadedStatus = status;
        loadedPreparation = preparation();
    }

    /**
     * Compares the bidding rules with a baseline, amounts by numeric value.
     * @param baseline loaded preparation, absent before the first load
     * @return true when nothing changed
     */
    private boolean samePreparation(Preparation baseline) {
        return baseline == null
                || baseline.mode() == mode && Objects.equals(baseline.durationMinutes(), durationMinutes)
                && Objects.equals(baseline.finalPhaseMinutes(), finalPhaseMinutes)
                && sameAmount(baseline.minIncrement(), minIncrement)
                && sameAmount(baseline.baseAmount(), baseAmount)
                && baseline.losingBidsPay() == losingBidsPay
                && baseline.allowRebidAfterWithdrawal() == allowRebidAfterWithdrawal;
    }

    private static boolean sameAmount(BigDecimal left, BigDecimal right) {
        return left == null ? right == null : right != null && left.compareTo(right) == 0;
    }

    /**
     * Separates stored or baseline values from their nullable input.
     * @param original source snapshot, possibly absent before opening
     * @return independent copy, or null when absent
     */
    private static AuctionItemSnapshot copySnapshot(AuctionItemSnapshot original) {
        if (original == null) {
            return null;
        }
        return original.toBuilder().build();
    }

    /** A scheduled auction cannot be persisted without its opening time. */
    private void validateSchedule() {
        if (status == AuctionStatus.SCHEDULED && scheduledStartAt == null) {
            throw new IllegalStateException("A scheduled auction requires its start time");
        }
    }

    /** Enforces prize snapshot completeness once the auction opens. */
    private void validateSnapshot() {
        if (loadedFrozen && (!snapshotFrozen || !Objects.equals(loadedSnapshot, itemSnapshot)
                || !Objects.equals(loadedSourceOfferId, sourceOfferId))) {
            throw new IllegalStateException("The opened auction item snapshot is immutable");
        }
        boolean requiresSnapshot = status != null && !status.isBeforeOpening()
                && status != AuctionStatus.CANCELLED;
        if (requiresSnapshot || snapshotFrozen) {
            if (itemSnapshot == null) {
                throw new IllegalStateException("An opened auction requires a complete item snapshot");
            }
            itemSnapshot.requireComplete();
            snapshotFrozen = true;
        }
    }
}
