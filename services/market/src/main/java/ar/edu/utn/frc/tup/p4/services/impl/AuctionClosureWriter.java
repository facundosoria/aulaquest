package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionClosePendingBidsException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Short database transaction closing one expired auction (Task-8417) or, on
 * staff request, one open auction early (US-8397). The
 * auction is reloaded and checked again before any change, so one that a
 * concurrent run or a cancellation already changed is left untouched.
 */
@Component
@RequiredArgsConstructor
public class AuctionClosureWriter {

    /** Result of an attempt that changed nothing. */
    private static final Closure SKIPPED = new Closure(Outcome.SKIPPED, Duration.ZERO);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Bid persistence, for the confirmed bid check. */
    private final AuctionBidRepository bids;
    /** Bid request persistence, for the in-flight check of a manual close. */
    private final AuctionBidAttemptRepository attempts;
    /** Application time source; the closing moment is its local time. */
    private final Clock clock;
    /** Records the final notice in the closing transaction. */
    private final AuctionNoticePublisher notices;

    /** Result of one closing attempt. */
    public enum Outcome {
        /** The auction had no confirmed bid and became {@code MARKED_DESERTED}. */
        DESERTED,
        /** The auction had a confirmed bid and moved to {@code EVALUATING_WINNER}. */
        EVALUATING_WINNER,
        /** It is no longer the expired open auction the sweep read; nothing to do. */
        SKIPPED
    }

    /**
     * What one closing attempt did.
     * @param outcome what happened to the auction
     * @param lag time from {@code ends_at} to the closing moment; zero when skipped
     */
    public record Closure(Outcome outcome, Duration lag) {
    }

    /**
     * Closes the auction when it is still the expired open auction the sweep
     * read. The row is locked before the confirmed bids are counted, so a
     * withdrawal of the only confirmed bid cannot slip between that count and
     * this write and leave the auction waiting for a winner that does not
     * exist. A concurrent run or cancellation that already changed the row
     * makes the flush fail with an optimistic locking exception, which rolls
     * this one back.
     * @param auctionId auction identifier
     * @param expectedVersion version the sweep read
     * @return what happened to the auction
     */
    @Transactional
    public Closure close(UUID auctionId, long expectedVersion) {
        LocalDateTime now = LocalDateTime.now(clock);
        AuctionEntity auction = auctions.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.OPEN
                || !Objects.equals(auction.getVersion(), expectedVersion)
                || auction.getEndsAt() == null || auction.getEndsAt().isAfter(now)) {
            return SKIPPED;
        }
        Outcome outcome = apply(auction, now, false);
        return new Closure(outcome, Duration.between(auction.getEndsAt(), now));
    }

    /**
     * Closes an open auction on staff request, before its scheduled end. It
     * takes the same lock, version check, deserted-or-evaluating decision and
     * notice as {@link #close(UUID, long)}, minus the {@code ends_at} guard.
     * Anything but a matching-version open auction of the course is refused,
     * changing nothing, and so is one with a bid or increase still waiting for
     * Accounting ({@link AuctionClosePendingBidsException}).
     * @param organizationId organization the auction must belong to
     * @param courseId course the auction must belong to
     * @param auctionId auction identifier
     * @param expectedVersion version the client read
     * @return the auction after closing
     */
    @Transactional
    public AuctionResponseDto closeManually(UUID organizationId, String courseId, UUID auctionId,
                                            long expectedVersion) {
        AuctionEntity auction = auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(organizationId, auctionId,
                courseId)
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en este curso."));
        AuctionVersionGuard.requireMatch(auction, expectedVersion);
        if (auction.getStatus() != AuctionStatus.OPEN) {
            throw new AuctionStateConflictException(auction.getStatus(),
                    "Solo se puede cerrar una subasta abierta.");
        }
        // A PENDING request is a hold creation or an increase Accounting has not
        // answered yet. Closing now would freeze the bidding while its answer is
        // still due, so the professor retries once it settles.
        if (attempts.existsByOrganizationIdAndAuctionIdAndStatus(auction.getOrganizationId(), auction.getId(),
                AuctionBidAttemptStatus.PENDING)) {
            throw new AuctionClosePendingBidsException();
        }
        try {
            apply(auction, LocalDateTime.now(clock), true);
        } catch (OptimisticLockingFailureException concurrent) {
            throw AuctionVersionGuard.lostUpdate(concurrent);
        }
        return AuctionResponseDto.from(auction);
    }

    /**
     * Single closing path shared by the sweep and the manual close: decides
     * between winner evaluation and deserted, flushes and announces a
     * deserted auction.
     * @param auction locked open auction
     * @param now closing moment
     * @param early whether the close is manual and may precede {@code ends_at}
     * @return what happened to the auction
     */
    private Outcome apply(AuctionEntity auction, LocalDateTime now, boolean early) {
        Outcome outcome;
        if (bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())) {
            if (early) {
                auction.closeEarlyForWinnerEvaluation(now);
            } else {
                auction.closeForWinnerEvaluation(now);
            }
            outcome = Outcome.EVALUATING_WINNER;
        } else {
            if (early) {
                auction.closeEarlyAsDeserted(now);
            } else {
                auction.closeAsDeserted(now);
            }
            outcome = Outcome.DESERTED;
        }
        auctions.saveAndFlush(auction);
        if (outcome == Outcome.DESERTED) {
            notices.closed(auction);
        }
        return outcome;
    }
}
