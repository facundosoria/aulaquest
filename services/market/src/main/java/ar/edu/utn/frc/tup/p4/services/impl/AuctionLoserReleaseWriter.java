package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldConfirmSettlement;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementAdminActionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.DispatchOutcome;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Short write transaction of one loser release (US #8397, Task #8419). It
 * writes the {@code HOLD_RELEASE_REQUESTED} command with reason
 * {@code AUCTION_LOST}, or {@code AUCTION_CANCELLED} during cancellation,
 * to the outbox and records the attempt on the step in
 * the same transaction. The bid row is locked first and held until commit;
 * the answer handler takes the same lock, so a release observation and a
 * dispatch never interleave. The step is then read and must still be a due,
 * unconfirmed release, and a stored observation (Accounting already released
 * the hold) confirms it with no command. The step's version still guards an
 * answer that confirms it meanwhile: the loser fails on commit and its
 * command is rolled back. No release is sent unless the auction is
 * {@code RELEASING_LOSERS} (decision D2); a stored observation still confirms
 * the step whatever the auction status is.
 *
 * <p>A {@code LOSER_CHARGE} step (DEC-048) goes through the same dispatch,
 * retries, replay and exhaustion, but writes {@code HOLD_CONFIRM_REQUESTED}
 * instead. It is never confirmed from an observation: a hold Accounting
 * already released or expired fails it, and so does a cancellation by the
 * administrator, with nothing sent. A failed charge is final.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionLoserReleaseWriter {

    /** Error recorded when the bid has no hold to release. */
    public static final String NO_HOLD_ERROR = "BID_HAS_NO_HOLD";

    /** Error recorded when the bid was already released. */
    public static final String ALREADY_RELEASED_ERROR = "BID_ALREADY_RELEASED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLoserReleaseWriter.class);

    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;

    /** Releases Accounting made before our command, by hold. */
    private final AuctionHoldReleaseObservationRepository observations;

    /** Stored bids, for the hold and the routing. */
    private final AuctionBidRepository bids;

    /** Auctions, to send releases only while the auction is releasing its losers. */
    private final AuctionRepository auctions;

    /** Ledger that records the attempt or the skip on the step. */
    private final AuctionSettlementLedger ledger;

    /** Port that writes the release command to the outbox. */
    private final BankHoldClient bankHoldClient;

    /** Administrator decisions, to release as cancelled after a cancellation. */
    private final AuctionSettlementAdminActionRepository adminActions;

    /** Retry wait and attempt budget (decision D3). */
    private final AuctionSettlementRetryPolicy retryPolicy;

    /** Closes the auction when a confirmation leaves nothing to settle. */
    private final AuctionSettlementCloser closer;

    /** Application clock. */
    private final Clock clock;

    /** Preserves the downstream idempotency identity after a lost reply. */
    private final AuctionSettlementCommandReplay commandReplay;

    /**
     * Sends the release, or the charge, of one step when it is still due. A
     * stored step snapshot does not authorize dispatch when the bid no longer
     * has a hold.
     *
     * @param organizationId organization of the step's auction; the step and its bid
     *     are read only inside it
     * @param stepId loser release or loser charge step to dispatch
     * @return what the transaction did
     */
    @Transactional
    public DispatchOutcome dispatch(UUID organizationId, Long stepId) {
        Long bidId = steps.findBidIdByOrganizationIdAndId(organizationId, stepId).orElse(null);
        if (bidId == null) {
            return DispatchOutcome.SKIPPED;
        }
        AuctionBidEntity bid = bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId)
                .orElseThrow(() -> new IllegalStateException("The loser step names an unknown bid"));
        AuctionSettlementStepEntity step = steps.findByOrganizationIdAndId(organizationId, stepId).orElse(null);
        if (step == null || !isDue(step)) {
            return DispatchOutcome.SKIPPED;
        }
        boolean charge = step.getStepType() == AuctionSettlementStepType.LOSER_CHARGE;
        String holdId = step.getHoldId() != null ? step.getHoldId() : bid.getHoldId();
        DispatchOutcome refused = refuse(step, bid, holdId);
        if (refused != null) {
            return refused;
        }
        if (!step.hasAttemptsLeft(retryPolicy.getMaxAttempts())) {
            return exhaust(step);
        }
        boolean retried = step.getAttempts() > 0;
        if (needsReplay(step)) {
            commandReplay.replay(step.getCommandEventId());
            ledger.recordAttempt(organizationId, stepId, step.getCommandEventId(),
                    retryPolicy.nextAttemptAt(LocalDateTime.now(clock)));
            return DispatchOutcome.RETRIED;
        }
        UUID commandId = UUID.randomUUID();
        SagaRouting routing =
                SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(), bid.getOrganizationId());
        if (charge) {
            bankHoldClient.confirmHold(routing, new BankHoldConfirmRequestDto(null, holdId,
                    BankHoldConfirmSettlement.AUCTION_LOST), commandId);
        } else {
            bankHoldClient.releaseHold(routing, new BankHoldReleaseRequestDto(null, holdId, releaseReason(step)),
                    commandId);
        }
        ledger.recordAttempt(organizationId, stepId, commandId, retryPolicy.nextAttemptAt(LocalDateTime.now(clock)));
        AuctionSettlementLog.step(LOGGER, Level.INFO,
                charge ? "settlement.charge.dispatched" : "settlement.release.dispatched", step, null);
        return retried ? DispatchOutcome.RETRIED : DispatchOutcome.DISPATCHED;
    }

    /**
     * Settles the step without a command when it must not be sent: a charge
     * of a cancelled auction, a hold Accounting already released (which
     * confirms a release and fails a charge), an auction not releasing its
     * losers, or a bid with no hold left.
     * @param step due loser step read in this transaction
     * @param bid locked bid of the step
     * @param holdId hold the command would act on
     * @return what was done instead, or {@code null} when the command may go
     */
    private DispatchOutcome refuse(AuctionSettlementStepEntity step, AuctionBidEntity bid, String holdId) {
        boolean charge = step.getStepType() == AuctionSettlementStepType.LOSER_CHARGE;
        if (charge && isCancelled(step)) {
            return fail(step, AuctionSettlementAdminServiceImpl.CANCELLED_ERROR, DispatchOutcome.CANCELLED);
        }
        boolean hasHold = hasHold(bid, holdId);
        Optional<AuctionHoldReleaseObservationEntity> released = hasHold
                ? observations.findByOrganizationIdAndHoldId(step.getOrganizationId(), holdId) : Optional.empty();
        if (released.isPresent()) {
            if (charge) {
                return fail(step, ALREADY_RELEASED_ERROR, DispatchOutcome.ALREADY_RELEASED);
            }
            confirmFromObservation(step.getOrganizationId(), step.getId(), released.get());
            return DispatchOutcome.RELEASED_BY_ACCOUNTING;
        }
        if (!isReleasingLosers(bid)) {
            return DispatchOutcome.NOT_RELEASING;
        }
        if (!hasHold) {
            return fail(step, NO_HOLD_ERROR, DispatchOutcome.NO_HOLD);
        }
        return bid.getStatus() == AuctionBidStatus.RELEASED
                ? fail(step, ALREADY_RELEASED_ERROR, DispatchOutcome.ALREADY_RELEASED) : null;
    }

    /**
     * Leaves the step failed once its attempts ran out: a release for the
     * administrator, a charge for good (decision D3).
     * @param step loser step with no attempts left
     * @return the exhausted outcome
     */
    private DispatchOutcome exhaust(AuctionSettlementStepEntity step) {
        String cause = step.getLastError() == null
                ? AuctionSettlementRetryWriter.NO_ANSWER_ERROR : step.getLastError();
        ledger.markFailed(step.getOrganizationId(), step.getId(),
                AuctionSettlementRetryWriter.EXHAUSTED_ERROR + ": " + cause, step.getAnswerEventId(), null);
        closeAfterFinalCharge(step);
        return DispatchOutcome.EXHAUSTED;
    }

    /**
     * Fails the step with no command and no retry.
     * @param step loser step read in this transaction
     * @param error error recorded on the step
     * @param outcome outcome to report
     * @return the given outcome
     */
    private DispatchOutcome fail(AuctionSettlementStepEntity step, String error, DispatchOutcome outcome) {
        ledger.markFailed(step.getOrganizationId(), step.getId(), error, null, null);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.step.failed", step, error);
        closeAfterFinalCharge(step);
        return outcome;
    }

    /**
     * Closes the auction when a failed charge, which is final, was the last
     * step left; a failed release still waits for the administrator.
     * @param step loser step just failed
     */
    private void closeAfterFinalCharge(AuctionSettlementStepEntity step) {
        if (step.getStepType() == AuctionSettlementStepType.LOSER_CHARGE) {
            closer.closeIfSettled(step.getAuctionId());
        }
    }

    /**
     * Whether the administrator cancelled the auction of the step; a charge
     * is then never sent (decision D4).
     * @param step loser step being sent
     * @return {@code true} when a cancellation is recorded
     */
    private boolean isCancelled(AuctionSettlementStepEntity step) {
        return adminActions.existsByOrganizationIdAndAuctionIdAndAction(step.getOrganizationId(),
                step.getAuctionId(), AuctionSettlementAdminActionType.CANCEL);
    }

    /**
     * Requires both a live bid hold reference and the settlement snapshot reference.
     * @param bid locked bidder
     * @param holdId reference chosen for this release
     * @return whether the hold is known
     */
    private static boolean hasHold(AuctionBidEntity bid, String holdId) {
        return bid.getHoldId() != null && !bid.getHoldId().isBlank() && holdId != null && !holdId.isBlank();
    }

    /**
     * Whether an earlier command has no negative answer and must retain its id.
     * @param step release awaiting a retry
     * @return whether the outcome of that command remains unknown
     */
    private static boolean needsReplay(AuctionSettlementStepEntity step) {
        return step.getCommandEventId() != null && step.getAnswerEventId() == null;
    }

    /**
     * Confirms a step that failed as {@code BID_ALREADY_RELEASED} because its
     * hold expired. For a losing bid an expiry is a release, so when the
     * hold has an expiry observation the step is confirmed from it, with no
     * command, instead of staying in error. The bid is locked first, like in
     * {@link #dispatch}. Any other step, or a hold with no expiry
     * observation, is left as it is.
     *
     * @param organizationId organization of the step's auction
     * @param stepId failed loser release step
     * @return {@code RELEASED_BY_ACCOUNTING} when confirmed, else {@code SKIPPED}
     */
    @Transactional
    public DispatchOutcome confirmExpired(UUID organizationId, Long stepId) {
        Long bidId = steps.findBidIdByOrganizationIdAndId(organizationId, stepId).orElse(null);
        if (bidId == null) {
            return DispatchOutcome.SKIPPED;
        }
        bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId);
        AuctionSettlementStepEntity step = steps.findByOrganizationIdAndId(organizationId, stepId).orElse(null);
        if (step == null || step.getStepType() != AuctionSettlementStepType.LOSER_RELEASE
                || step.getStatus() != AuctionSettlementStepStatus.FAILED
                || !ALREADY_RELEASED_ERROR.equals(step.getLastError()) || step.getHoldId() == null) {
            return DispatchOutcome.SKIPPED;
        }
        Optional<AuctionHoldReleaseObservationEntity> expired =
                observations.findByOrganizationIdAndHoldId(organizationId, step.getHoldId())
                .filter(o -> AuctionHoldReleaseObservationEntity.EXPIRED_REASON.equals(o.getReason()));
        if (expired.isEmpty()) {
            return DispatchOutcome.SKIPPED;
        }
        confirmFromObservation(organizationId, stepId, expired.get());
        return DispatchOutcome.RELEASED_BY_ACCOUNTING;
    }

    /**
     * Reason of the release command: {@code AUCTION_CANCELLED} for every hold of
     * an auction the administrator cancelled (decision D2.4), otherwise
     * {@code AUCTION_LOST}.
     *
     * @param step release step being sent
     * @return the release reason
     */
    private BankHoldReleaseReason releaseReason(AuctionSettlementStepEntity step) {
        return isCancelled(step) ? BankHoldReleaseReason.AUCTION_CANCELLED : BankHoldReleaseReason.AUCTION_LOST;
    }

    /**
     * Whether the auction of the bid is releasing its losers, the only state in
     * which the automatic release is sent (decision D2: losers are released
     * after the winner was charged and delivered, and a failed settlement keeps
     * every pending hold for the administrator). The auction is read after the
     * bid row was locked, the same order the winner settlement uses (bid,
     * auction, step), and only read: it is not locked.
     *
     * @param bid locked bid of the step
     * @return {@code true} when the auction is {@code RELEASING_LOSERS}
     */
    private boolean isReleasingLosers(AuctionBidEntity bid) {
        return auctions.findById(bid.getAuctionId()).map(AuctionEntity::getStatus)
                .filter(status -> status == AuctionStatus.RELEASING_LOSERS).isPresent();
    }

    /**
     * Confirms the step from a release Accounting already made, instead of
     * sending a second one. The observation is the only attempt: it is a
     * synthetic one, with {@code command_event_id = answer_event_id} (see
     * {@link ar.edu.utn.frc.tup.p4.listeners.AuctionLoserReleaseAnswerHandler}).
     *
     * @param organizationId organization of the step's auction
     * @param stepId step to confirm
     * @param observation release seen for the step's hold
     */
    private void confirmFromObservation(UUID organizationId, Long stepId,
            AuctionHoldReleaseObservationEntity observation) {
        ledger.recordAttempt(organizationId, stepId, observation.getEventId(), null);
        ledger.markConfirmed(organizationId, stepId, observation.getEventId());
        steps.findByOrganizationIdAndId(organizationId, stepId)
                .ifPresent(confirmed -> closer.closeIfSettled(confirmed.getAuctionId()));
    }

    /**
     * Whether the step is a release or a charge to send now: pending, or in
     * flight or failed with a next attempt that is due (the retry of decision
     * D3). A confirmed step never is, nor a failed charge, which has no next
     * attempt.
     *
     * @param step step read in this transaction
     * @return {@code true} when a command must be sent
     */
    private boolean isDue(AuctionSettlementStepEntity step) {
        boolean sendable = step.getStatus() != AuctionSettlementStepStatus.CONFIRMED;
        LocalDateTime next = step.getNextAttemptAt();
        return step.getStepType().isPerLosingBid() && sendable
                && next != null && !next.isAfter(LocalDateTime.now(clock));
    }
}
