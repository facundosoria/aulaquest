package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Withdraws a confirmed bid of a blind auction on behalf of its student
 * (US-8395, Task-8413). The withdrawal excludes the student from bidding again,
 * unless the auction lets a withdrawn bidder bid again
 * ({@code allow_rebid_after_withdrawal}); it moves the bid to
 * {@link AuctionBidStatus#WITHDRAWN} and sends the single release command of
 * its hold; the bid becomes {@link AuctionBidStatus#RELEASED} once Accounting
 * answers {@code HOLD_RELEASED}. The bid it acts on is the student's live
 * one; with none, a repeat answers the latest withdrawal.
 */
@Component
@RequiredArgsConstructor
public class AuctionBidWithdrawalService {

    /** Auction aggregate repository. */
    private final AuctionRepository auctionRepository;
    /** Bids of the auctions. */
    private final AuctionBidRepository bidRepository;
    /** Pending attempts of the bidders. */
    private final AuctionBidAttemptRepository attemptRepository;
    /** Persisted auction-bid exclusions. */
    private final AuctionBidExclusionRepository exclusionRepository;
    /** Enrollment and market validation of the bidders. */
    private final PurchaseValidationService purchaseValidationService;
    /** Outbox-backed Accounting hold commands. */
    private final BankHoldClient bankHoldClient;
    /** Transaction boundary of the withdrawal. */
    private final TransactionTemplate transactionTemplate;
    /** Application clock the withdrawal window is evaluated with. */
    private final Clock clock;
    /** Push signal of the staff bids table (tpi-market#445). */
    private final AuctionBidsResourceSignal bidsSignal;

    /**
     * Withdraws the confirmed bid of a student in a blind, open auction.
     *
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param studentId authenticated student
     * @return the withdrawn bid and whether its refund is still pending
     */
    public AuctionBidWithdrawalResponseDto withdraw(UUID organizationId, String courseId, UUID auctionId,
                                                    String studentId) {
        String student = studentId == null ? null : studentId.trim();
        purchaseValidationService.validateStudentCanPurchase(courseId, student);
        return transactionTemplate.execute(status ->
                withdrawInTransaction(organizationId, courseId, auctionId, student));
    }

    /**
     * Withdraws the bid of the student, serialized on the auction row and then
     * on the bid row. The auction is read unlocked only to reject a non-blind
     * mode, because the mode never changes and a rejection must not lock or
     * write anything; the status and the window are then validated on the
     * locked auction, and the current instant is read once both locks are
     * held, so the window is never judged with a timestamp taken while waiting
     * for the lock. A withdrawal that already happened is answered again
     * before the window guard: a retry of a successful withdrawal never turns
     * into a rejection once the auction closed.
     *
     * @param organizationId organization the auction must belong to
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param student authenticated student
     * @return the withdrawn bid and its refund state
     */
    private AuctionBidWithdrawalResponseDto withdrawInTransaction(UUID organizationId, String courseId,
                                                                  UUID auctionId, String student) {
        requireWithdrawalMode(findAuction(organizationId, courseId, auctionId));
        AuctionEntity auction = findAuctionForUpdate(organizationId, courseId, auctionId);
        Optional<AuctionBidEntity> ownBid = bidRepository.findLiveBidForUpdate(organizationId, auctionId, student);
        if (ownBid.isEmpty()) {
            Optional<AuctionBidEntity> withdrawn = bidRepository.findLatestBid(organizationId, auctionId, student)
                    .filter(this::isAlreadyWithdrawn);
            if (withdrawn.isPresent()) {
                return toWithdrawal(withdrawn.get());
            }
        }
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        requireWithdrawableWindow(auction, now);
        requireNoPendingAttempt(organizationId, auctionId, student);
        AuctionBidEntity bid = ownBid.orElseThrow(() -> new AuctionBidAdmissionException(HttpStatus.CONFLICT,
                MarketErrorCode.MARKET_AUCTION_BID_NOT_WITHDRAWABLE,
                AuctionBidAdmissionException.params("auctionId", auctionId),
                "No tenés una oferta confirmada que retirar en esta subasta."));
        requireWithdrawableState(bid);
        if (!auction.isAllowRebidAfterWithdrawal()) {
            excludeStudent(organizationId, auctionId, student, now);
        }
        bid.withdraw(now);
        bidRepository.saveAndFlush(bid);
        bidsSignal.changed(bid);
        releaseWithdrawnHold(bid);
        return toWithdrawal(bid);
    }

    /**
     * Tells whether the withdrawal already happened for this bid. The bid is
     * {@link AuctionBidStatus#WITHDRAWN} while the refund is pending and
     * becomes {@link AuctionBidStatus#RELEASED} when Accounting answers, so the
     * persisted withdrawal instant is the marker that keeps a later repeat
     * idempotent in both states. A bid released without a withdrawal never
     * carries it.
     *
     * @param bid current bid of the student
     * @return true when this bid was already withdrawn
     */
    private boolean isAlreadyWithdrawn(AuctionBidEntity bid) {
        return bid.getWithdrawnAt() != null;
    }

    /**
     * Requires a blind auction: a visible auction rejects the withdrawal in
     * both its visible and its sealed final phase, keyed on the mode. An
     * auction whose losing bids pay their hold (DEC-048) rejects it too; both
     * rules are immutable once the auction opened, so they need no lock.
     *
     * @param auction auction receiving the withdrawal
     */
    private static void requireWithdrawalMode(AuctionEntity auction) {
        if (auction.getMode() != AuctionMode.BLIND) {
            throw new AuctionBidAdmissionException(HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED,
                    AuctionBidAdmissionException.params("mode", auction.getMode()),
                    "Solo podés retirar una oferta confirmada en una subasta a ciegas.");
        }
        if (auction.isLosingBidsPay()) {
            throw new AuctionBidAdmissionException(HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY,
                    AuctionBidAdmissionException.params("losingBidsPay", true),
                    "En esta subasta las ofertas perdedoras pagan: no podés retirar tu oferta.");
        }
    }

    /**
     * Requires an open auction inside its window, so a closed, cancelled or
     * expired auction rejects the withdrawal with no monetary effect.
     *
     * @param auction auction receiving the withdrawal
     * @param now current application instant
     */
    private static void requireWithdrawableWindow(AuctionEntity auction, LocalDateTime now) {
        boolean started = auction.getStartsAt() != null && !now.isBefore(auction.getStartsAt());
        boolean notEnded = auction.getEndsAt() != null && now.isBefore(auction.getEndsAt());
        if (auction.getStatus() != AuctionStatus.OPEN || !started || !notEnded) {
            throw new AuctionBidAdmissionException(HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_CLOSED,
                    AuctionBidAdmissionException.params("status", auction.getStatus(),
                            "startsAt", auction.getStartsAt(), "endsAt", auction.getEndsAt()),
                    "La subasta ya no admite el retiro de ofertas.");
        }
    }

    /**
     * Requires no in-flight attempt of the student: an increase still waiting
     * for Accounting would answer against a bid that no longer exists.
     *
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param student authenticated student
     */
    private void requireNoPendingAttempt(UUID organizationId, UUID auctionId, String student) {
        if (attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(
                organizationId, auctionId, student, AuctionBidAttemptStatus.PENDING).isPresent()) {
            throw new AuctionBidAttemptInProgressException(auctionId);
        }
    }

    /**
     * Requires a confirmed bid, the only state a withdrawal can leave.
     *
     * @param bid bid of the student in the auction
     */
    private static void requireWithdrawableState(AuctionBidEntity bid) {
        if (bid.getStatus() != AuctionBidStatus.ACTIVE && bid.getStatus() != AuctionBidStatus.OUTBID) {
            throw new AuctionBidAdmissionException(HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_AUCTION_BID_NOT_WITHDRAWABLE,
                    AuctionBidAdmissionException.params("status", bid.getStatus()),
                    "La oferta no se puede retirar en su estado actual.");
        }
    }

    /**
     * Records the exclusion that stops the student from bidding again in the
     * auction. An exclusion already persisted keeps its own reason: it already
     * blocks the student, and the unique key allows only one.
     *
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param student withdrawn student
     * @param now application instant of the exclusion
     */
    private void excludeStudent(UUID organizationId, UUID auctionId, String student, LocalDateTime now) {
        if (exclusionRepository.findByOrganizationIdAndAuctionIdAndStudentId(organizationId, auctionId, student)
                .isPresent()) {
            return;
        }
        exclusionRepository.saveAndFlush(AuctionBidExclusionEntity.exclude(
                organizationId, auctionId, student, AuctionBidExclusionReason.WITHDRAWN, now));
    }

    /**
     * Sends the single release command of the withdrawn bid, routed as its own
     * {@code AUCTION_BID} aggregate. The bid keeps its state until Accounting
     * answers {@code HOLD_RELEASED}.
     *
     * @param bid withdrawn bid
     */
    private void releaseWithdrawnHold(AuctionBidEntity bid) {
        if (bid.getHoldId() == null || bid.getHoldId().isBlank()) {
            return;
        }
        bankHoldClient.releaseHold(
                SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(), bid.getOrganizationId()),
                new BankHoldReleaseRequestDto(null, bid.getHoldId(),
                        BankHoldReleaseReason.AUCTION_BID_WITHDRAWN));
    }

    /**
     * Finds the auction of the course.
     *
     * @param organizationId organization the auction must belong to
     * @param courseId course the auction belongs to
     * @param auctionId auction identifier
     * @return the auction
     */
    private AuctionEntity findAuction(UUID organizationId, String courseId, UUID auctionId) {
        return auctionRepository.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .orElseThrow(() -> auctionNotFound(auctionId, courseId));
    }

    /**
     * Finds and locks the auction of the course, the first lock of the
     * withdrawal.
     *
     * @param organizationId organization the auction must belong to
     * @param courseId course the auction belongs to
     * @param auctionId auction identifier
     * @return the locked auction
     */
    private AuctionEntity findAuctionForUpdate(UUID organizationId, String courseId, UUID auctionId) {
        return auctionRepository.findByOrganizationIdAndIdAndCourseIdForUpdate(organizationId, auctionId, courseId)
                .orElseThrow(() -> auctionNotFound(auctionId, courseId));
    }

    /**
     * Builds the not-found failure of a withdrawal.
     *
     * @param auctionId auction identifier
     * @param courseId course the auction was looked up in
     * @return the failure to throw
     */
    private static AuctionNotFoundException auctionNotFound(UUID auctionId, String courseId) {
        return new AuctionNotFoundException(String.format(
                "La subasta con id '%s' no existe en el curso '%s'.", auctionId, courseId));
    }

    /**
     * Builds the answer of a withdrawal or of its repeat from the persisted
     * withdrawal instant, so a replay answers the original moment.
     *
     * @param bid withdrawn bid
     * @return the withdrawal answer
     */
    private static AuctionBidWithdrawalResponseDto toWithdrawal(AuctionBidEntity bid) {
        return new AuctionBidWithdrawalResponseDto(bid.getId(), bid.getAuctionId(), bid.getStatus(),
                bid.getAmount(), bid.getStatus() == AuctionBidStatus.WITHDRAWN, bid.getWithdrawnAt());
    }
}
