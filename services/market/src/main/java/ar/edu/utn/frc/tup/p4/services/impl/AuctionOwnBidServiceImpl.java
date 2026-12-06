package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionOwnBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Read-only implementation of the student's own bid query (US-8396, Task-11470).
 * It applies the same course, auction and exclusion guards as bidding and
 * only ever returns the requester's own confirmed bid, so other students'
 * data never leaks in any phase.
 */
@Service
@RequiredArgsConstructor
public class AuctionOwnBidServiceImpl implements AuctionOwnBidService {

    /** Bids repository. */
    private final AuctionBidRepository bidRepository;

    /** Auctions repository, scoped by course. */
    private final AuctionRepository auctionRepository;

    /** Persisted exclusions that keep a student out of an auction. */
    private final AuctionBidExclusionRepository exclusionRepository;

    /** Shared enrollment and market guard. */
    private final PurchaseValidationService purchaseValidationService;

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public AuctionOwnBidResponseDto getOwnBid(UUID organizationId, String courseId, UUID auctionId,
            String studentId) {
        String student = studentId == null ? null : studentId.trim();
        purchaseValidationService.validateStudentCanPurchase(courseId, student);
        if (auctionRepository.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId).isEmpty()) {
            throw new AuctionNotFoundException(String.format(
                    "La subasta con id '%s' no existe en el curso '%s'.", auctionId, courseId));
        }
        if (exclusionRepository.findByOrganizationIdAndAuctionIdAndStudentId(organizationId, auctionId, student).isPresent()) {
            throw new AuctionBidStudentExcludedException(auctionId);
        }

        return bidRepository.findLiveBid(organizationId, auctionId, student)
                .filter(bid -> bid.getStatus() != null && bid.getStatus().isConfirmed())
                .map(AuctionOwnBidServiceImpl::toDto)
                .orElseThrow(() -> new AuctionOwnBidNotFoundException(auctionId));
    }

    private static AuctionOwnBidResponseDto toDto(AuctionBidEntity bid) {
        return new AuctionOwnBidResponseDto(
                bid.getId(),
                bid.getAuctionId(),
                bid.getStatus(),
                bid.getAmount(),
                bid.getHoldId(),
                bid.getHoldExpiresAt(),
                bid.getCreatedAt(),
                bid.getWithdrawnAt()
        );
    }
}
