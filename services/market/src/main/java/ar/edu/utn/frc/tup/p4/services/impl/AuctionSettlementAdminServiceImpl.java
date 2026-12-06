package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionSettlementAdminResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionSettlementAdminStepDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementAdminActionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementAdminActionEntity.StatusChange;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementAdminActionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementAdminService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.AdminOutcome;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Administrator's retry and cancellation of a failed settlement (US #8397,
 * Task #8419; decision D2.4). Each call runs in one transaction under the lock
 * of the auction row, so two calls serialize and the second finds the first
 * one's effect. The action only changes persisted state: the sweeps send the
 * commands, once, as they do for any step, so a repeated call can never
 * duplicate one.
 *
 * <p>Every decision that changes something writes its audit row in the same
 * transaction and a structured line to the log. The row of a cancellation is
 * also what makes the loser release machinery release as
 * {@code AUCTION_CANCELLED}.
 * A cancellation is refused once the winner was charged: a confirmed hold
 * cannot be released, so the only way forward is to retry the delivery.</p>
 *
 * <p>A loser charge (DEC-048) is never renewed: its failure is final. A
 * cancellation fails every unsent charge and releases every hold instead.</p>
 */
@Service
@RequiredArgsConstructor
public class AuctionSettlementAdminServiceImpl implements AuctionSettlementAdminService {

    /** Error of the steps a cancellation leaves unsent. */
    public static final String CANCELLED_ERROR = "AUCTION_CANCELLED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementAdminServiceImpl.class);

    /** States where the settlement is under way; a retry only renews failures. */
    private static final Set<AuctionStatus> SETTLING = EnumSet.of(AuctionStatus.CONFIRMING_LEDGER,
            AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS);

    /** Auctions, locked for the duration of the action. */
    private final AuctionRepository auctions;

    /** Stored bids, to read the winner's hold. */
    private final AuctionBidRepository bids;

    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;

    /** Ledger that fails the winner steps and registers the winner's release. */
    private final AuctionSettlementLedger ledger;

    /** Audit rows of the decisions. */
    private final AuctionSettlementAdminActionRepository actions;

    /** Closes the auction when the cancellation leaves nothing to release. */
    private final AuctionSettlementCloser closer;

    /** Retry wait and attempt budget, reported to the administrator. */
    private final AuctionSettlementRetryMetrics metrics;

    /** Application clock. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AuctionSettlementAdminResponseDto retry(UUID organizationId, UUID auctionId, String actorId) {
        AuctionSettlementAdminActionType action = AuctionSettlementAdminActionType.RETRY;
        AuctionEntity auction = lock(organizationId, auctionId, action);
        AuctionStatus before = auction.getStatus();
        boolean repeated = actions.existsByOrganizationIdAndAuctionIdAndAction(organizationId, auctionId, action)
                && SETTLING.contains(before);
        boolean failedRelease = before == AuctionStatus.RELEASING_LOSERS
                && steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId).stream()
                        .anyMatch(step ->
                        step.getStepType() == AuctionSettlementStepType.LOSER_RELEASE
                                && step.getStatus() == AuctionSettlementStepStatus.FAILED);
        boolean cancelling = actions.existsByOrganizationIdAndAuctionIdAndAction(organizationId, auctionId,
                AuctionSettlementAdminActionType.CANCEL);
        if (!retryAllowed(before, cancelling, repeated, failedRelease)) {
            throw rejected(action, before, "Only a failed settlement or failed loser release can be retried");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<AuctionSettlementStepEntity> all =
                steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId);
        int renewed = 0;
        for (AuctionSettlementStepEntity step : all) {
            // A cancellation never resumes the winner's charge or delivery, and
            // a failed loser charge is final.
            boolean eligible = step.getStepType() != AuctionSettlementStepType.LOSER_CHARGE
                    && (!cancelling || step.getStepType().isPerLosingBid());
            renewed += eligible && step.rearm(now) ? 1 : 0;
        }
        AuctionStatus after = before;
        if (before == AuctionStatus.FAILED_SETTLEMENT) {
            after = firstUnconfirmedWinnerState(all);
            auction.transitionTo(after);
            auctions.saveAndFlush(auction);
        }
        steps.saveAll(all);
        boolean applied = renewed > 0 || after != before;
        if (applied) {
            audit(organizationId, auctionId, action, actorId, new StatusChange(before, after), renewed, now);
        }
        metrics.recordAdminAction(action, applied ? AdminOutcome.APPLIED : AdminOutcome.ALREADY_APPLIED);
        return summary(auction, action, applied, all);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AuctionSettlementAdminResponseDto cancel(UUID organizationId, UUID auctionId, String actorId) {
        AuctionSettlementAdminActionType action = AuctionSettlementAdminActionType.CANCEL;
        AuctionEntity auction = lock(organizationId, auctionId, action);
        AuctionStatus before = auction.getStatus();
        if (actions.existsByOrganizationIdAndAuctionIdAndAction(organizationId, auctionId, action)) {
            metrics.recordAdminAction(action, AdminOutcome.ALREADY_APPLIED);
            return summary(auction, action, false,
                    steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId));
        }
        if (before != AuctionStatus.FAILED_SETTLEMENT) {
            throw rejected(action, before, "Only an auction with a failed settlement can be cancelled");
        }
        List<AuctionSettlementStepEntity> all =
                steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId);
        if (all.stream().anyMatch(AuctionSettlementAdminServiceImpl::unsafeToCancel)) {
            throw rejected(action, before, "The winner charge is confirmed or uncertain: "
                    + "reconcile or retry settlement instead");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int touched = leaveUnsent(all) + registerRemainingReleases(auction, now) + renewFailedReleases(all, now);
        auction.transitionTo(AuctionStatus.RELEASING_LOSERS);
        auctions.saveAndFlush(auction);
        audit(organizationId, auctionId, action, actorId,
                new StatusChange(before, AuctionStatus.RELEASING_LOSERS), touched, now);
        closer.closeIfSettled(auctionId);
        metrics.recordAdminAction(action, AdminOutcome.APPLIED);
        return summary(auction, action, true,
                steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId));
    }

    /**
     * Whether a retry applies. While cancelling, only the recovery of the
     * releases counts: a failed release, or an already audited retry whose
     * releases are still being recovered. Otherwise a failed settlement, a
     * failed release or an already audited retry.
     *
     * @param before state of the auction
     * @param cancelling whether the administrator cancelled the auction
     * @param repeated whether the retry was already audited while settling
     * @param failedRelease whether a loser release is failed
     * @return {@code true} when the request is valid
     */
    private static boolean retryAllowed(AuctionStatus before, boolean cancelling, boolean repeated,
            boolean failedRelease) {
        if (cancelling) {
            return failedRelease || repeated && before == AuctionStatus.RELEASING_LOSERS;
        }
        return before == AuctionStatus.FAILED_SETTLEMENT || repeated || failedRelease;
    }

    /**
     * Locks the auction, counting the rejection when it does not exist in the
     * organization.
     *
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param action action being taken
     * @return the locked auction
     */
    private AuctionEntity lock(UUID organizationId, UUID auctionId, AuctionSettlementAdminActionType action) {
        // Acquire every bidder before the auction, matching Accounting callbacks.
        bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(organizationId, auctionId,
                Arrays.asList(AuctionBidStatus.values()))
                .forEach(bid -> bids.findByOrganizationIdAndIdForUpdate(organizationId, bid.getId()));
        return auctions.findByOrganizationIdAndIdForUpdate(organizationId, auctionId).orElseThrow(() -> {
            metrics.recordAdminAction(action, AdminOutcome.REJECTED);
            return new AuctionNotFoundException("Auction not found: " + auctionId);
        });
    }

    /**
     * Counts a rejection and builds its exception.
     *
     * @param action action being taken
     * @param status state of the auction
     * @param message explanation
     * @return the conflict to throw
     */
    private AuctionStateConflictException rejected(AuctionSettlementAdminActionType action, AuctionStatus status,
            String message) {
        metrics.recordAdminAction(action, AdminOutcome.REJECTED);
        return new AuctionStateConflictException(status, message);
    }

    /**
     * State a failed auction goes back to: the one that awaits its first
     * unconfirmed winner step, in the order of the settlement (charge first).
     *
     * @param all steps of the auction
     * @return {@code CONFIRMING_LEDGER}, {@code CREDITING_ITEM} or, when both
     *         winner steps are confirmed, {@code RELEASING_LOSERS}
     */
    private static AuctionStatus firstUnconfirmedWinnerState(List<AuctionSettlementStepEntity> all) {
        if (isUnconfirmed(all, AuctionSettlementStepType.LEDGER_CONFIRM)) {
            return AuctionStatus.CONFIRMING_LEDGER;
        }
        return isUnconfirmed(all, AuctionSettlementStepType.ITEM_CREDIT)
                ? AuctionStatus.CREDITING_ITEM : AuctionStatus.RELEASING_LOSERS;
    }

    /**
     * Whether the auction has a step of a type that is not confirmed.
     *
     * @param all steps of the auction
     * @param type kind of step
     * @return {@code true} when one exists and is unresolved
     */
    private static boolean isUnconfirmed(List<AuctionSettlementStepEntity> all, AuctionSettlementStepType type) {
        return all.stream().anyMatch(step -> step.getStepType() == type && !step.isResolved());
    }

    /**
     * Fails the unconfirmed winner steps and loser charges for good, so no
     * sweep sends them: the item is never delivered and nobody is charged;
     * every hold is released instead.
     *
     * @param all steps of the auction
     * @return how many steps were closed
     */
    private int leaveUnsent(List<AuctionSettlementStepEntity> all) {
        int closed = 0;
        for (AuctionSettlementStepEntity step : all) {
            if (step.getStepType() != AuctionSettlementStepType.LOSER_RELEASE && !step.isResolved()) {
                ledger.markFailed(step.getOrganizationId(), step.getId(), CANCELLED_ERROR, null, null);
                closed++;
            }
        }
        return closed;
    }

    /**
     * Registers every missing hold release under the already acquired bid locks.
     * @param auction failed auction being cancelled
     * @param now action moment
     * @return number of newly registered release steps
     */
    private int registerRemainingReleases(AuctionEntity auction, LocalDateTime now) {
        int registered = 0;
        for (AuctionBidEntity bid : bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(
                auction.getOrganizationId(), auction.getId(), Arrays.asList(AuctionBidStatus.values()))) {
            if (bid.getHoldId() != null && !bid.getHoldId().isBlank()
                    && steps.findByOrganizationIdAndStepTypeAndBidId(auction.getOrganizationId(),
                            AuctionSettlementStepType.LOSER_RELEASE, bid.getId()).isEmpty()) {
                steps.saveAndFlush(AuctionSettlementStepEntity.pending(auction.getOrganizationId(), auction.getId(),
                        AuctionSettlementStepType.LOSER_RELEASE, bid.getId(), bid.getHoldId(), now));
                registered++;
            }
        }
        return registered;
    }

    /**
     * Refuses cancellation after delivery or without definitive evidence of no debit.
     * INVALID_HOLD_STATE is deliberately excluded: it may mean already committed.
     * @param step persisted settlement step
     * @return whether releasing winner funds would be unsafe
     */
    private static boolean unsafeToCancel(AuctionSettlementStepEntity step) {
        if (step.getStepType() == AuctionSettlementStepType.ITEM_CREDIT) {
            return step.getCommandEventId() != null;
        }
        if (step.getStepType() != AuctionSettlementStepType.LEDGER_CONFIRM) {
            return false;
        }
        if (step.isResolved()) {
            return true;
        }
        if (step.getCommandEventId() == null) {
            return false;
        }
        String error = step.getLastError() == null ? "" : step.getLastError().split(":", 2)[0];
        boolean endedHold = Set.of("HOLD_EXPIRED", "HOLD_RELEASED").contains(error);
        boolean firstNegative = step.getAttempts() == 1 && Set.of("HOLD_NOT_FOUND", "ACCOUNT_NOT_FOUND",
                "ACCOUNT_INACTIVE", "INSUFFICIENT_BALANCE").contains(error);
        return step.getAnswerEventId() == null || step.getNextAttemptAt() != null || !endedHold && !firstNegative;
    }

    /**
     * Renews the failed releases, so the cancellation sends them again.
     *
     * @param all steps of the auction
     * @param now moment of the cancellation
     * @return how many steps were renewed
     */
    private static int renewFailedReleases(List<AuctionSettlementStepEntity> all, LocalDateTime now) {
        int renewed = 0;
        for (AuctionSettlementStepEntity step : all) {
            if (step.getStepType() == AuctionSettlementStepType.LOSER_RELEASE
                    && step.getStatus() == AuctionSettlementStepStatus.FAILED && step.rearm(now)) {
                renewed++;
            }
        }
        return renewed;
    }

    /**
     * Writes the audit row and the structured log line of a decision.
     *
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param action decision taken
     * @param actorId administrator
     * @param statusChange state before and after the decision
     * @param affectedSteps steps touched
     * @param now moment of the decision
     */
    private void audit(UUID organizationId, UUID auctionId, AuctionSettlementAdminActionType action,
            String actorId, StatusChange statusChange, int affectedSteps, LocalDateTime now) {
        actions.save(AuctionSettlementAdminActionEntity.of(organizationId, auctionId, action, actorId, statusChange,
                affectedSteps, now));
        LOGGER.info("AUDIT auction_settlement_admin_action action={} auction_id={} actor_id={} status_before={} "
                + "status_after={} affected_steps={}", action, auctionId, actorId, statusChange.before(),
                statusChange.after(), affectedSteps);
    }

    /**
     * Builds the response from the current persisted state.
     *
     * @param auction the auction
     * @param action action requested
     * @param applied whether it changed something
     * @param all steps of the auction
     * @return the summary
     */
    private AuctionSettlementAdminResponseDto summary(AuctionEntity auction,
            AuctionSettlementAdminActionType action, boolean applied, List<AuctionSettlementStepEntity> all) {
        return AuctionSettlementAdminResponseDto.builder().auctionId(auction.getId()).action(action)
                .applied(applied).status(auction.getStatus())
                .steps(all.stream().map(step -> AuctionSettlementAdminStepDto.builder()
                        .stepType(step.getStepType()).bidId(step.getBidId()).status(step.getStatus())
                        .attempts(step.getAttempts()).lastError(step.getLastError())
                        .nextAttemptAt(step.getNextAttemptAt()).build()).toList())
                .build();
    }
}
