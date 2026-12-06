package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionBidStandings;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionBidsResourceSignal;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementLog;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Applies asynchronous Accounting answers to the auction bid and its pending
 * attempt. #8412 edits the implementation created by the hold-dispatch task
 * in place: a second implementation bean would make the port injection
 * ambiguous.
 */
@Component
@RequiredArgsConstructor
public class AuctionBidHoldEventHandlerImpl implements AuctionBidHoldEventHandler {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionBidHoldEventHandlerImpl.class);

    /** Accounting reason of a confirm rejected because the hold expired. */
    private static final String REASON_HOLD_EXPIRED = "HOLD_EXPIRED";

    /** Accounting reason of a command on a hold that is no longer pending. */
    private static final String REASON_INVALID_HOLD_STATE = "INVALID_HOLD_STATE";

    /**
     * States a bid leaves for {@code RELEASED} when its hold ends. The winner,
     * a charged bid and a rejected one keep theirs, except the winner of a
     * cancelled auction, which was never charged (Task #14266).
     */
    private static final Set<AuctionBidStatus> RELEASED_BY_HOLD_END = Collections.unmodifiableSet(EnumSet.of(
            AuctionBidStatus.HOLD_REQUESTED, AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID,
            AuctionBidStatus.WITHDRAWN));

    /** Bid repository. */
    private final AuctionBidRepository bidRepository;
    /** Pending bid attempt repository. */
    private final AuctionBidAttemptRepository attemptRepository;
    /** Confirmed revision audit repository. */
    private final AuctionBidRevisionRepository revisionRepository;
    /** Auction aggregate repository. */
    private final AuctionRepository auctionRepository;
    /** Transaction boundary for asynchronous hold answers. */
    private final TransactionTemplate transactionTemplate;
    /** Application time source. */
    private final Clock clock;
    /** Visible standings recomputed after each confirmation. */
    private final AuctionBidStandings standings;
    /** Transactional outbox for returning holds granted after closure. */
    private final BankHoldClient holdClient;
    /** Announces a confirmed change of leader (US-8395 / Task-11471). */
    private final AuctionNoticePublisher notices;
    /** Settlement steps, to tell a losing bid's charge (DEC-048). */
    private final AuctionSettlementStepRepository settlementSteps;
    /** Push signal of the staff bids table (tpi-market#445). */
    private final AuctionBidsResourceSignal bidsSignal;

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldResult(Long bidId, BankHoldResultDto result) {
        transactionTemplate.executeWithoutResult(status -> bidRepository.findById(bidId).ifPresentOrElse(bid -> {
            if (bid.getStatus() != AuctionBidStatus.HOLD_REQUESTED) {
                LOGGER.warn("Ignoring auction bid hold result: bidId={}, status={}, result={}",
                        bidId, bid.getStatus(), result);
                return;
            }
            if (result instanceof BankHoldResultDto.Granted granted) {
                onGranted(bid, granted);
            } else if (result instanceof BankHoldResultDto.Rejected) {
                onHoldRejected(bid);
            }
        }, () -> LOGGER.warn("Ignoring auction bid hold result: bidId={} not found", bidId)));
    }

    /**
     * Admits a granted hold only while the auction is open and unexpired.
     * Otherwise returns it without changing the winner candidate snapshot.
     *
     * @param bid bid waiting for its hold
     * @param granted Accounting grant
     */
    private void onGranted(AuctionBidEntity bid, BankHoldResultDto.Granted granted) {
        // Serialize admission with the closure sweep. Bid @Version also protects
        // a callback loaded before a competing callback acquired this auction lock.
        AuctionEntity auction = auctionRepository.findByIdForUpdate(bid.getAuctionId()).orElseThrow();
        if (bid.getHoldId() != null) {
            return; // A late grant already has a release in the same committed outbox.
        }
        LocalDateTime now = now();
        bid.setHoldId(granted.holdId());
        bid.setHoldExpiresAt(granted.expiresAt() == null ? null
                : LocalDateTime.ofInstant(granted.expiresAt(), ZoneOffset.UTC));
        if (auction.getStatus() != AuctionStatus.OPEN || auction.getEndsAt() == null
                || !auction.getEndsAt().isAfter(now)) {
            releaseLateHold(bid, auction);
            return;
        }
        bid.setStatus(AuctionBidStatus.ACTIVE);
        attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(bid.getOrganizationId(),
                bid.getAuctionId(), bid.getStudentId(), AuctionBidAttemptStatus.PENDING)
                .ifPresent(attempt -> confirmAndAudit(bid, attempt, bid.getAmount(), now));
    }

    /**
     * Returns a hold excluded from the final candidate snapshot. The bid remains
     * HOLD_REQUESTED until Accounting acknowledges the release; it never enters
     * the confirmed standings. Both the rejection and the release command commit
     * with the stored hold id, making redelivery harmless.
     *
     * @param bid pending bid that received its hold too late
     * @param auction locked auction whose admission window has ended
     */
    private void releaseLateHold(AuctionBidEntity bid, AuctionEntity auction) {
        attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(bid.getOrganizationId(),
                bid.getAuctionId(), bid.getStudentId(), AuctionBidAttemptStatus.PENDING)
                .ifPresent(AuctionBidAttemptEntity::reject);
        BankHoldReleaseReason reason = auction.getStatus() == AuctionStatus.CANCELLED
                ? BankHoldReleaseReason.AUCTION_CANCELLED : BankHoldReleaseReason.AUCTION_LOST;
        holdClient.releaseHold(SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(),
                bid.getOrganizationId()), new BankHoldReleaseRequestDto(null, bid.getHoldId(), reason));
        LOGGER.info("Returning late auction bid hold: auctionId={}, bidId={}, status={}",
                auction.getId(), bid.getId(), auction.getStatus());
    }

    /**
     * Marks the rejected bid and its pending request.
     *
     * @param bid bid whose hold was rejected
     */
    private void onHoldRejected(AuctionBidEntity bid) {
        bid.setStatus(AuctionBidStatus.REJECTED);
        attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(bid.getOrganizationId(),
                bid.getAuctionId(), bid.getStudentId(), AuctionBidAttemptStatus.PENDING)
                .ifPresent(AuctionBidAttemptEntity::reject);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyIncreaseResult(Long bidId, BankHoldIncreaseResultDto result) {
        transactionTemplate.executeWithoutResult(status -> bidRepository.findById(bidId).ifPresentOrElse(
                bid -> onIncreaseResult(bid, result),
                () -> LOGGER.warn("Ignoring auction bid increase result: bidId={} not found", bidId)));
    }

    /**
     * Applies an increase answer to the bid it was requested for. An answer
     * without a pending request was already applied (or the bid moved on), so
     * it changes nothing.
     *
     * @param bid bid whose increase was requested
     * @param result Accounting increase answer
     */
    private void onIncreaseResult(AuctionBidEntity bid, BankHoldIncreaseResultDto result) {
        // Same lock, taken before anything else, as onGranted: a close (manual or
        // scheduled) and an in-flight increase are serialized on the auction row.
        AuctionEntity auction = auctionRepository.findByIdForUpdate(bid.getAuctionId()).orElseThrow();
        if (bid.getWithdrawnAt() != null) {
            // Late answer of a withdrawn entry: the pending attempt is the next entry's.
            LOGGER.warn("Ignoring auction bid increase result of a withdrawn entry: bidId={}, result={}",
                    bid.getId(), result);
            return;
        }
        Optional<AuctionBidAttemptEntity> pending =
                attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(bid.getOrganizationId(),
                bid.getAuctionId(), bid.getStudentId(), AuctionBidAttemptStatus.PENDING);
        if (pending.isEmpty()) {
            LOGGER.warn("Ignoring auction bid increase result without a pending attempt: bidId={}, result={}",
                    bid.getId(), result);
            return;
        }
        AuctionBidAttemptEntity attempt = pending.get();
        if (!bid.getStatus().isConfirmed()) {
            attempt.reject();
            LOGGER.warn("Rejecting auction bid increase answered outside the confirmed states: "
                    + "bidId={}, status={}", bid.getId(), bid.getStatus());
            return;
        }
        if (result instanceof BankHoldIncreaseResultDto.Increased increased) {
            onIncreased(bid, attempt, increased, auction);
        } else if (result instanceof BankHoldIncreaseResultDto.Rejected rejected) {
            attempt.reject();
            LOGGER.warn("Auction bid increase rejected: bidId={}, reason={}", bid.getId(), rejected.reason());
        }
    }

    /**
     * Raises the confirmed total, confirms the request and audits the new
     * revision. The previous confirmed total still holds on a rejection, so
     * only a granted increase reaches this method.
     *
     * @param bid bid whose hold was increased
     * @param attempt request that asked for the increase
     * @param increased Accounting increase
     * @param auction locked auction of the bid
     */
    private void onIncreased(AuctionBidEntity bid, AuctionBidAttemptEntity attempt,
            BankHoldIncreaseResultDto.Increased increased, AuctionEntity auction) {
        if (bid.getHoldId() != null && !bid.getHoldId().equals(increased.holdId())) {
            LOGGER.warn("Ignoring auction bid increase of another hold: bidId={}, holdId={}, expected={}",
                    bid.getId(), increased.holdId(), bid.getHoldId());
            return;
        }
        LocalDateTime now = now();
        if (auction.getStatus() != AuctionStatus.OPEN || auction.getEndsAt() == null
                || !auction.getEndsAt().isAfter(now)) {
            rejectLateIncrease(bid, attempt, increased, auction);
            return;
        }
        bid.applyIncrease(increased.totalAmount());
        confirmAndAudit(bid, attempt, increased.totalAmount(), now);
    }

    /**
     * Refuses an increase that Accounting answered once the bidding closed. The
     * bid keeps its confirmed total and standings, so the winner evaluated at
     * closing cannot change. Accounting already raised the hold, so the line
     * carries both totals for reconciliation: releasing a losing bid frees the
     * whole hold, while a winning bid is charged the Accounting total.
     *
     * @param bid bid whose increase arrived too late
     * @param attempt request that asked for the increase
     * @param increased Accounting increase
     * @param auction locked auction whose bidding is over
     */
    private void rejectLateIncrease(AuctionBidEntity bid, AuctionBidAttemptEntity attempt,
            BankHoldIncreaseResultDto.Increased increased, AuctionEntity auction) {
        attempt.reject();
        AuctionSettlementLog.auction(LOGGER, Level.ERROR, "settlement.bid.late_increase", auction.getId(),
                "bidId=" + bid.getId() + " auctionStatus=" + auction.getStatus()
                        + " accountingTotal=" + increased.totalAmount() + " confirmedTotal=" + bid.getAmount(),
                0L);
    }

    /**
     * Confirms the request, appends the audit revision of the confirmed total
     * and refreshes the standings the bid participates in. Only here, with the
     * hold or increase confirmed, can a bid take the lead, so only here is an
     * {@code AUCTION_OUTBID} announced, in the same transaction. The new
     * revision is a new row of the staff bids table, so it is signalled too.
     *
     * @param bid confirmed bid
     * @param attempt request that produced the confirmation
     * @param confirmedTotal confirmed total of the bid
     * @param now application instant of the confirmation
     */
    private void confirmAndAudit(AuctionBidEntity bid, AuctionBidAttemptEntity attempt,
            BigDecimal confirmedTotal, LocalDateTime now) {
        attempt.confirmWith(bid.getId());
        AuctionBidRevisionEntity revision = appendRevision(bid, attempt, confirmedTotal, now);
        refreshVisibleStandings(bid, revision, now);
        bidsSignal.changed(bid);
    }

    /**
     * Appends the next immutable revision of the bid, numbered after the ones
     * already audited.
     *
     * @param bid confirmed bid
     * @param attempt request that produced the revision
     * @param confirmedTotal confirmed total of the bid
     * @param now application instant of the confirmation
     * @return the persisted revision
     */
    private AuctionBidRevisionEntity appendRevision(AuctionBidEntity bid, AuctionBidAttemptEntity attempt,
            BigDecimal confirmedTotal, LocalDateTime now) {
        long sequence = revisionRepository.countByOrganizationIdAndBidId(bid.getOrganizationId(), bid.getId()) + 1L;
        return revisionRepository.save(AuctionBidRevisionEntity.confirmed(bid.getOrganizationId(),
                bid.getId(), bid.getAuctionId(),
                attempt.getId(), sequence, confirmedTotal, now));
    }

    /**
     * Recomputes the visible standings of the auction of the confirmed bid
     * ({@link AuctionBidStandings}) and announces the bids it displaced.
     *
     * @param bid bid just confirmed
     * @param revision revision that confirmed it
     * @param now application instant of the confirmation
     */
    private void refreshVisibleStandings(AuctionBidEntity bid, AuctionBidRevisionEntity revision,
            LocalDateTime now) {
        Optional<AuctionEntity> found =
                auctionRepository.findByOrganizationIdAndId(bid.getOrganizationId(), bid.getAuctionId());
        if (found.isEmpty()) {
            LOGGER.warn("Skipping auction bid standings without its auction: bidId={}, auctionId={}",
                    bid.getId(), bid.getAuctionId());
            return;
        }
        // A newly granted bid is temporarily ACTIVE even if a higher hold
        // confirmed first. It never displaced itself or previously led.
        List<AuctionBidEntity> displaced = standings.refresh(found.get(), now).stream()
                .filter(candidate -> !candidate.getId().equals(bid.getId())).toList();
        notices.outbid(found.get(), displaced, revision.getId());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyConfirmResult(UUID organizationId, Long bidId, BankHoldConfirmResultDto result) {
        LOGGER.info("Auction bid hold confirmation received for settlement: bidId={}, outcome={}",
                bidId, result == null ? "none" : result.getClass().getSimpleName());
        transactionTemplate.executeWithoutResult(status -> bidRepository
                .findByOrganizationIdAndId(organizationId, bidId)
                .ifPresent(bid -> onConfirmResult(bid, result)));
    }

    /**
     * Moves a losing bid of an auction whose losing bids pay (DEC-048, design
     * D6) once the answer was applied to its {@code LOSER_CHARGE} step: a
     * confirmed charge makes it {@code CHARGED}; a charge rejected because
     * the hold expired releases it, as an expiry would. The winner and a bid
     * with no charge keep their state.
     *
     * @param bid bid whose hold the answer is about
     * @param result Accounting confirm answer
     */
    private void onConfirmResult(AuctionBidEntity bid, BankHoldConfirmResultDto result) {
        if (bid.getStatus() == AuctionBidStatus.WINNING) {
            return;
        }
        Optional<AuctionSettlementStepEntity> charge = settlementSteps.findByOrganizationIdAndStepTypeAndBidId(
                bid.getOrganizationId(), AuctionSettlementStepType.LOSER_CHARGE, bid.getId());
        if (charge.isEmpty()) {
            return;
        }
        if (result instanceof BankHoldConfirmResultDto.Confirmed && charge.get().isResolved()) {
            bid.setStatus(AuctionBidStatus.CHARGED);
            LOGGER.info("Losing auction bid charged: bidId={}, auctionId={}", bid.getId(), bid.getAuctionId());
        } else if (result instanceof BankHoldConfirmResultDto.Failed failed
                && REASON_HOLD_EXPIRED.equals(failed.reason()) && RELEASED_BY_HOLD_END.contains(bid.getStatus())) {
            bid.setStatus(AuctionBidStatus.RELEASED);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldReleased(Long bidId, String holdId) {
        applyHoldEnd(bidId, holdId, "released");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldExpired(Long bidId, String holdId) {
        applyHoldEnd(bidId, holdId, "expired");
    }

    private void applyHoldEnd(Long bidId, String holdId, String outcome) {
        transactionTemplate.executeWithoutResult(status -> bidRepository.findById(bidId).ifPresentOrElse(bid -> {
            if (bid.getHoldId() != null && !bid.getHoldId().equals(holdId)) {
                LOGGER.warn("Ignoring auction bid hold {} with mismatched holdId: bidId={}, holdId={}",
                        outcome, bidId, holdId);
                return;
            }
            AuctionBidStatus previous = bid.getStatus();
            if (RELEASED_BY_HOLD_END.contains(previous)
                    || previous == AuctionBidStatus.WINNING && isAuctionCancelled(bid)) {
                bid.setStatus(AuctionBidStatus.RELEASED);
                bidsSignal.released(bid, previous);
            }
        }, () -> LOGGER.warn("Ignoring auction bid hold {}: bidId={} not found", outcome, bidId)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean applyReleaseRejected(Long bidId, String holdId, String reason) {
        if (!REASON_INVALID_HOLD_STATE.equals(reason)) {
            return false;
        }
        AtomicBoolean applied = new AtomicBoolean();
        transactionTemplate.executeWithoutResult(status -> bidRepository.findById(bidId).ifPresent(bid -> {
            boolean sameHold = holdId == null || bid.getHoldId() == null || bid.getHoldId().equals(holdId);
            if (!sameHold || !isAuctionCancelled(bid)) {
                return;
            }
            // A cancelled auction never charged its bids: the hold was released by Accounting.
            applied.set(true);
            AuctionBidStatus previous = bid.getStatus();
            if (RELEASED_BY_HOLD_END.contains(previous) || previous == AuctionBidStatus.WINNING) {
                bid.setStatus(AuctionBidStatus.RELEASED);
                bidsSignal.released(bid, previous);
            }
        }));
        return applied.get();
    }

    /**
     * Tells whether the bid's auction is cancelled, so its hold was never charged.
     *
     * @param bid the bid
     * @return {@code true} when the auction exists and is {@code CANCELLED}
     */
    private boolean isAuctionCancelled(AuctionBidEntity bid) {
        return auctionRepository.findById(bid.getAuctionId())
                .map(auction -> auction.getStatus() == AuctionStatus.CANCELLED)
                .orElse(false);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
