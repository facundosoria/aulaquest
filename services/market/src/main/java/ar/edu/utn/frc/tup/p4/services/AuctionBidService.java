package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;

import java.util.UUID;

/** Registers idempotent pending auction-bid attempts and withdrawals. */
public interface AuctionBidService {

    /**
     * Registers an admitted bid attempt without creating a confirmed bid or
     * a hold command.
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course containing the auction
     * @param auctionId auction receiving the bid
     * @param studentId authenticated student
     * @param request requested total and idempotency key
     * @return accepted attempt, or the original response on an idempotent replay
     */
    AuctionBidResponseDto register(UUID organizationId, String courseId, UUID auctionId, String studentId,
                                   AuctionBidRequestDto request);

    /**
     * Withdraws the confirmed bid of a student in a blind auction: excludes the
     * student from bidding again and requests the release of the hold that
     * backs the bid. A repeat answers the already withdrawn bid without a
     * second exclusion or release (US-8395, Task-8413).
     *
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param studentId authenticated student
     * @return the withdrawn bid and whether its refund is still pending
     */
    AuctionBidWithdrawalResponseDto withdraw(UUID organizationId, String courseId, UUID auctionId,
                                             String studentId);
}
