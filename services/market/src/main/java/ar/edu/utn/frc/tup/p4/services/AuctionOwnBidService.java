package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;

import java.util.UUID;

/**
 * Read-only access to the authenticated student's own bid in an auction.
 * Phase-aware privacy: never exposes other students' data.
 */
public interface AuctionOwnBidService {

    /**
     * Returns the authenticated student's confirmed bid in the auction.
     *
     * @param organizationId organization of the caller; another one's auction reads as
     *     missing
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param studentId authenticated student
     * @return the student's confirmed bid
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException when
     *         the auction does not exist in the course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException
     *         when the student is excluded from the auction
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException
     *         when the student has no confirmed bid in the auction
     */
    AuctionOwnBidResponseDto getOwnBid(UUID organizationId, String courseId, UUID auctionId, String studentId);
}
