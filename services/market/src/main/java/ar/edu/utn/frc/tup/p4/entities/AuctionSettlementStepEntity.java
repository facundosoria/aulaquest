package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Persistent progress of one settlement step of an auction (US #8397, Task
 * #12132), so a settlement can resume after a failure or a restart without
 * repeating an effect that was already confirmed.
 *
 * <p>Every step names the bid it settles: the item credit and the ledger
 * confirmation name the winning bid, a release names its losing bid. The
 * schema keeps one step per auction for each winner step type and one
 * release per losing bid, and the bid must belong to the same auction.</p>
 *
 * <p>The step knows nothing of the order of the steps nor of the retry
 * policy, which are not ratified: the caller supplies the next attempt
 * moment. {@link AuctionSettlementStepStatus#CONFIRMED} is terminal; every
 * later attempt, failure or confirmation is ignored and reported as not
 * applied.</p>
 */
@Entity
@Table(name = "auction_settlement_steps",
        uniqueConstraints = @UniqueConstraint(name = AuctionSettlementStepEntity.BID_STEP_CONSTRAINT,
                columnNames = {"auction_id", "step_type", "bid_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionSettlementStepEntity {

    /** Unique constraint that keeps one step of a type per bid. */
    public static final String BID_STEP_CONSTRAINT = "uk_auction_settlement_step_bid";

    /**
     * Partial unique index that keeps one winner step of a type per auction
     * (PostgreSQL only).
     */
    public static final String WINNER_STEP_INDEX = "uk_auction_settlement_step_winner";

    /** Maximum length kept of the last error. */
    public static final int LAST_ERROR_LENGTH = 500;

    /** Length of the hold id, as in the bids. */
    private static final int HOLD_ID_LENGTH = 100;

    /** Length of the enum columns. */
    private static final int ENUM_LENGTH = 30;

    /** Own identity ({@code BIGSERIAL}), usable as a saga correlation. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Auction being settled. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Organization inherited from the settled auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Bid the step settles: the winning one or a losing one. */
    @Column(name = "bid_id", nullable = false, updatable = false)
    private Long bidId;

    /** Kind of step. */
    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false, updatable = false, length = ENUM_LENGTH)
    private AuctionSettlementStepType stepType;

    /** Current progress. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private AuctionSettlementStepStatus status;

    /** Commands sent for the step so far. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** When the step is due again; {@code null} means no automatic retry. */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    /** Last error code or short reason; never a secret nor a stack trace. */
    @Column(name = "last_error", length = LAST_ERROR_LENGTH)
    private String lastError;

    /** Accounting hold the step acts on, when it has one. */
    @Column(name = "hold_id", length = HOLD_ID_LENGTH, updatable = false)
    private String holdId;

    /** Event id of the last command sent for the step. */
    @Column(name = "command_event_id")
    private UUID commandEventId;

    /** Event id of the last answer applied to the step. */
    @Column(name = "answer_event_id")
    private UUID answerEventId;

    /** Moment of the confirmation; set only when confirmed. */
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    /** Optimistic concurrency token managed by JPA. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Registration moment, in the application clock. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Last change moment, in the application clock. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Registers a step with no command sent; it is due at once, so a crash
     * before the first command still leaves it to a retry.
     * @param organizationId organization of the auction
     * @param auctionId auction being settled
     * @param stepType kind of step
     * @param bidId bid the step settles
     * @param holdId Accounting hold the step acts on, or {@code null}
     * @param now registration moment
     * @return a new {@link AuctionSettlementStepStatus#PENDING} step
     */
    public static AuctionSettlementStepEntity pending(UUID organizationId, UUID auctionId,
            AuctionSettlementStepType stepType, Long bidId,
            String holdId, LocalDateTime now) {
        require(organizationId != null, "A settlement step requires its organization");
        require(auctionId != null, "A settlement step requires its auction");
        require(stepType != null, "A settlement step requires its type");
        require(bidId != null, "A settlement step requires the bid it settles");
        require(now != null, "A settlement step requires its registration moment");
        AuctionSettlementStepEntity step = new AuctionSettlementStepEntity();
        step.auctionId = auctionId;
        step.organizationId = organizationId;
        step.stepType = stepType;
        step.bidId = bidId;
        step.holdId = holdId;
        step.status = AuctionSettlementStepStatus.PENDING;
        step.nextAttemptAt = now;
        step.createdAt = now;
        step.updatedAt = now;
        return step;
    }

    /**
     * Records a command sent for the step; its answer is now awaited.
     * @param commandId event id of the command
     * @param nextAttempt when to retry without an answer, or {@code null}
     * @param now moment of the attempt
     * @return {@code false}, with no change, when the step is confirmed
     */
    @SuppressWarnings("PMD.NullAssignment")
    public boolean recordAttempt(UUID commandId, LocalDateTime nextAttempt, LocalDateTime now) {
        require(commandId != null, "An attempt requires its command event id");
        if (isResolved()) {
            return false;
        }
        this.status = AuctionSettlementStepStatus.IN_FLIGHT;
        this.attempts++;
        this.commandEventId = commandId;
        this.answerEventId = null;
        this.nextAttemptAt = nextAttempt;
        this.updatedAt = now;
        return true;
    }

    /**
     * Records a rejection or a failed attempt; the step stays unresolved.
     * @param error error code or short reason, cut to
     *              {@value #LAST_ERROR_LENGTH} characters
     * @param answerId event id of the rejection, or {@code null}
     * @param nextAttempt when to retry, or {@code null} for no retry
     * @param now moment of the failure
     * @return {@code false}, with no change, when the step is confirmed
     */
    public boolean markFailed(String error, UUID answerId, LocalDateTime nextAttempt, LocalDateTime now) {
        require(error != null && !error.isBlank(), "A failure requires its error");
        if (isResolved()) {
            return false;
        }
        this.status = AuctionSettlementStepStatus.FAILED;
        this.lastError = error.length() > LAST_ERROR_LENGTH ? error.substring(0, LAST_ERROR_LENGTH) : error;
        this.answerEventId = answerId;
        this.nextAttemptAt = nextAttempt;
        this.updatedAt = now;
        return true;
    }

    /**
     * Records the positive answer; the step is resolved for good. Only an
     * answer to a sent command confirms: a missing answer reference or a
     * step with no sent command is rejected and stays unresolved. A renewed
     * budget retains the prior canonical command: its late positive answer
     * restores one attempt as evidence before confirming.
     * @param answerId event id of the positive answer, required
     * @param now moment of the confirmation
     * @return {@code false}, with no change, when it was already confirmed
     * @throws IllegalStateException when no command was ever sent
     */
    @SuppressWarnings("PMD.NullAssignment")
    public boolean markConfirmed(UUID answerId, LocalDateTime now) {
        require(answerId != null, "A confirmation requires its answer event id");
        require(now != null, "A confirmation requires its moment");
        if (isResolved()) {
            return false;
        }
        if (attempts == 0 && commandEventId == null) {
            throw new IllegalStateException("A settlement step cannot be confirmed before a command is sent");
        }
        // Budget renewal retains the already sent canonical command. A late
        // success is evidence of that attempt even before the next sweep.
        this.attempts = Math.max(1, attempts);
        this.status = AuctionSettlementStepStatus.CONFIRMED;
        this.answerEventId = answerId;
        this.confirmedAt = now;
        this.nextAttemptAt = null;
        this.updatedAt = now;
        return true;
    }

    /**
     * Renews the attempt budget of a failed step and makes it due at once, so
     * the next sweep sends its command again (an administrator's retry). The
     * last error is kept as the history of why it stopped.
     * @param now moment of the renewal
     * @return {@code false}, with no change, unless the step is a terminal
     *         failure: a failed step with a next attempt is a recovery already
     *         scheduled (renewed, or a transient failure waiting its retry)
     */
    public boolean rearm(LocalDateTime now) {
        require(now != null, "A renewal requires its moment");
        boolean recoveryScheduled = nextAttemptAt != null;
        if (status != AuctionSettlementStepStatus.FAILED || recoveryScheduled) {
            return false;
        }
        this.attempts = 0;
        this.nextAttemptAt = now;
        this.updatedAt = now;
        return true;
    }

    /**
     * Whether another command may be sent within the attempt budget.
     * @param maxAttempts commands allowed in total
     * @return {@code true} while fewer commands than the budget were sent
     */
    public boolean hasAttemptsLeft(int maxAttempts) {
        return attempts < maxAttempts;
    }

    /**
     * Whether the step is confirmed, the only resolved state.
     * @return {@code true} when confirmed
     */
    public boolean isResolved() {
        return status == AuctionSettlementStepStatus.CONFIRMED;
    }

    /**
     * Fails with an {@link IllegalArgumentException} when the condition does
     * not hold.
     * @param condition condition to check
     * @param message failure message
     */
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
