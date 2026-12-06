package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Settlement ledger over {@code auction_settlement_steps} (US #8397, Task
 * #12132). Moments come from the application clock, truncated to the
 * microsecond precision of the columns. Concurrent changes on one step are
 * resolved by its {@code @Version}: the loser fails with an optimistic
 * locking exception and must reload, so a late rejection can never overwrite
 * a confirmation. The step set is registered whole, under a lock on the
 * winner resolution row, and only for the resolved winner and bids of the
 * same auction. An auction whose losing bids pay (DEC-048) gets one charge per
 * losing bid instead of one release; a failed charge is final and counts as
 * settled (decision D3).
 */
@Service
@RequiredArgsConstructor
public class AuctionSettlementLedgerImpl implements AuctionSettlementLedger {

    /** The only resolved status. */
    private static final AuctionSettlementStepStatus RESOLVED = AuctionSettlementStepStatus.CONFIRMED;

    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;

    /** Winner resolutions: the source of the winner and the marker. */
    private final AuctionWinnerResolutionRepository resolutions;

    /** Stored bids, to check the settled ones and read their holds. */
    private final AuctionBidRepository bids;

    /** Auctions, to read whether the losing bids pay. */
    private final AuctionRepository auctions;

    /** Persistence context, to lock and refresh the resolution row. */
    private final EntityManager entityManager;

    /** Application clock. */
    private final Clock clock;

    /**
     * Registers the whole settlement step set of a resolved auction.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param losingBidIds bids to release, or to charge when the losing bids
     *     pay, chosen by the caller
     * @return the registered steps
     */
    @Override
    @Transactional
    public List<AuctionSettlementStepEntity> registerSettlement(UUID organizationId, UUID auctionId,
            Collection<Long> losingBidIds) {
        if (losingBidIds == null || losingBidIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("The losing bids must be given, without nulls");
        }
        SortedSet<Long> losers = new TreeSet<>(losingBidIds);
        if (losers.size() != losingBidIds.size()) {
            throw new IllegalArgumentException("A losing bid cannot be repeated");
        }
        AuctionWinnerResolutionEntity resolution = lockedResolution(organizationId, auctionId);
        Long winner = resolution.getWinningBidId();
        if (losers.contains(winner)) {
            throw new IllegalArgumentException("The winning bid cannot be released as a loser");
        }
        if (resolution.isSettlementRegistered()) {
            return alreadyRegistered(organizationId, auctionId, losers);
        }
        Map<Long, AuctionBidEntity> stored = bidsOf(organizationId, auctionId, winner, losers);
        LocalDateTime now = now();
        String winnerHold = stored.get(winner).getHoldId();
        AuctionSettlementStepType loserStep = loserStepOf(organizationId, auctionId);
        List<AuctionSettlementStepEntity> registered = new ArrayList<>();
        registered.add(steps.saveAndFlush(AuctionSettlementStepEntity.pending(organizationId, auctionId,
                AuctionSettlementStepType.ITEM_CREDIT, winner, winnerHold, now)));
        registered.add(steps.saveAndFlush(AuctionSettlementStepEntity.pending(organizationId, auctionId,
                AuctionSettlementStepType.LEDGER_CONFIRM, winner, winnerHold, now)));
        for (Long loser : losers) {
            registered.add(steps.saveAndFlush(AuctionSettlementStepEntity.pending(organizationId, auctionId,
                    loserStep, loser, stored.get(loser).getHoldId(), now)));
        }
        resolution.markSettlementRegistered(now);
        resolutions.saveAndFlush(resolution);
        return registered;
    }

    /**
     * Locks the winner resolution row and reads it again from the database:
     * the caller may already hold the entity, loaded before another
     * registration committed, so the marker must not come from that copy.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return the locked, current resolution
     */
    private AuctionWinnerResolutionEntity lockedResolution(UUID organizationId, UUID auctionId) {
        AuctionWinnerResolutionEntity resolution = resolutions.findByOrganizationIdAndAuctionId(organizationId,
                auctionId)
                .orElseThrow(() -> new IllegalStateException("The auction has no winner resolution"));
        entityManager.refresh(resolution, LockModeType.PESSIMISTIC_WRITE);
        return resolution;
    }

    /**
     * Step registered per losing bid: a charge when the auction makes its
     * losing bids pay, a release otherwise. The flag is immutable once the
     * auction opened, so reading it unlocked is safe.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return {@code LOSER_CHARGE} or {@code LOSER_RELEASE}
     */
    private AuctionSettlementStepType loserStepOf(UUID organizationId, UUID auctionId) {
        AuctionEntity auction = auctions.findByOrganizationIdAndId(organizationId, auctionId)
                .orElseThrow(() -> new IllegalStateException("The resolved auction does not exist"));
        return auction.isLosingBidsPay() ? AuctionSettlementStepType.LOSER_CHARGE
                : AuctionSettlementStepType.LOSER_RELEASE;
    }

    /**
     * Returns the step set of an auction already registered, when it was
     * registered with the same losing bids.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param losers requested losing bids
     * @return the stored steps
     */
    private List<AuctionSettlementStepEntity> alreadyRegistered(UUID organizationId, UUID auctionId,
            SortedSet<Long> losers) {
        List<AuctionSettlementStepEntity> existing =
                steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(organizationId, auctionId);
        Long winner = resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId)
                .map(AuctionWinnerResolutionEntity::getWinningBidId).orElse(null);
        Set<Long> registeredLosers = existing.stream()
                .filter(step -> step.getStepType().isPerLosingBid())
                .filter(step -> !step.getBidId().equals(winner))
                .map(AuctionSettlementStepEntity::getBidId)
                .collect(Collectors.toSet());
        if (!registeredLosers.equals(losers)) {
            throw new IllegalStateException("The settlement of the auction was registered with other losing bids");
        }
        return existing;
    }

    /**
     * Loads the winner and the losing bids, all of the auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param winner winning bid
     * @param losers losing bids
     * @return stored bids by id
     */
    private Map<Long, AuctionBidEntity> bidsOf(UUID organizationId, UUID auctionId, Long winner, Set<Long> losers) {
        List<Long> ids = new ArrayList<>(losers);
        ids.add(winner);
        Map<Long, AuctionBidEntity> stored = bids.findByOrganizationIdAndIdIn(organizationId, ids).stream()
                .collect(Collectors.toMap(AuctionBidEntity::getId, Function.identity()));
        for (Long id : ids) {
            AuctionBidEntity bid = stored.get(id);
            if (bid == null || !organizationId.equals(bid.getOrganizationId())
                    || !auctionId.equals(bid.getAuctionId())) {
                throw new IllegalArgumentException("Every settled bid must be a stored bid of the auction");
            }
        }
        return stored;
    }

    /**
     * Records a command sent for the step.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param commandEventId event id of the command
     * @param nextAttemptAt when to retry without an answer, or {@code null}
     * @return {@code false} when the step is confirmed and nothing changed
     */
    @Override
    @Transactional
    public boolean recordAttempt(UUID organizationId, Long stepId, UUID commandEventId, LocalDateTime nextAttemptAt) {
        return load(organizationId, stepId).recordAttempt(commandEventId, nextAttemptAt, now());
    }

    /**
     * Records a rejection or a failed attempt.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param error error code or short reason
     * @param answerEventId event id of the rejection, or {@code null}
     * @param nextAttemptAt when to retry, or {@code null} for no retry
     * @return {@code false} when the step is confirmed and nothing changed
     */
    @Override
    @Transactional
    public boolean markFailed(UUID organizationId, Long stepId, String error, UUID answerEventId,
            LocalDateTime nextAttemptAt) {
        return load(organizationId, stepId).markFailed(error, answerEventId, nextAttemptAt, now());
    }

    /**
     * Records the positive answer of the step.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param answerEventId event id of the answer
     * @return {@code false} when it was already confirmed
     */
    @Override
    @Transactional
    public boolean markConfirmed(UUID organizationId, Long stepId, UUID answerEventId) {
        return load(organizationId, stepId).markConfirmed(answerEventId, now());
    }

    /**
     * Lists the unresolved steps of an auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return its steps not confirmed yet
     */
    @Override
    @Transactional(readOnly = true)
    public List<AuctionSettlementStepEntity> findUnresolved(UUID organizationId, UUID auctionId) {
        return steps.findByOrganizationIdAndAuctionIdAndStatusNotOrderByIdAsc(organizationId, auctionId, RESOLVED);
    }

    /**
     * Lists the unresolved steps due now.
     * @param limit maximum number of steps
     * @return due steps, the longest overdue first
     */
    @Override
    @Transactional(readOnly = true)
    public List<AuctionSettlementStepEntity> findDue(int limit) {
        return steps.findDue(RESOLVED, now(), Limit.of(limit));
    }

    /**
     * Lists the unresolved steps registered before a cutoff.
     * @param cutoff registration moment the steps must precede
     * @param limit maximum number of steps
     * @return the oldest unresolved steps first
     */
    @Override
    @Transactional(readOnly = true)
    public List<AuctionSettlementStepEntity> findPendingOlderThan(LocalDateTime cutoff, int limit) {
        return steps.findPendingOlderThan(RESOLVED, cutoff, Limit.of(limit));
    }

    /**
     * Whether the auction is resolved, its step set registered and every
     * step confirmed, a failed loser charge aside (decision D3).
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return {@code true} only when nothing is left to settle
     */
    @Override
    @Transactional(readOnly = true)
    public boolean allResolved(UUID organizationId, UUID auctionId) {
        boolean registered = resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId)
                .map(AuctionWinnerResolutionEntity::isSettlementRegistered).orElse(false);
        return registered && !steps.existsUnsettled(organizationId, auctionId,
                EnumSet.allOf(AuctionSettlementStepType.class), RESOLVED);
    }

    /**
     * Whether the auction is resolved, its step set registered and every
     * loser step settled: releases confirmed, charges confirmed or failed.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return {@code true} only when no release is left
     */
    @Override
    @Transactional(readOnly = true)
    public boolean allReleasesResolved(UUID organizationId, UUID auctionId) {
        boolean registered = resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId)
                .map(AuctionWinnerResolutionEntity::isSettlementRegistered).orElse(false);
        return registered && !steps.existsUnsettled(organizationId, auctionId,
                AuctionSettlementStepType.perLosingBid(), RESOLVED);
    }

    /**
     * Loads a step for a change.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @return the step
     */
    private AuctionSettlementStepEntity load(UUID organizationId, Long stepId) {
        return steps.findByOrganizationIdAndId(organizationId, stepId)
                .orElseThrow(() -> new NoSuchElementException("Unknown auction settlement step " + stepId));
    }

    /**
     * Current moment at column precision.
     * @return now in the application clock
     */
    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
