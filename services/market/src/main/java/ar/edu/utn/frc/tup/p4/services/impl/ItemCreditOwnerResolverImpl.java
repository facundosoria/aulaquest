package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ItemCreditOwnerResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link ItemCreditOwnerResolver} (US-9472 T04) over orders,
 * goal contributions and auction winners. A numeric reference only ever names
 * an order. Runs outside any transaction, before the item credited handler
 * opens its own.
 */
@Service
@RequiredArgsConstructor
public class ItemCreditOwnerResolverImpl implements ItemCreditOwnerResolver {

    /**
     * Orders, looked up first.
     */
    private final OrderRepository orderRepository;

    /**
     * Goal contributions, looked up when no active order has the reference.
     */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * Auctions, looked up last, by their id.
     */
    private final AuctionRepository auctionRepository;

    /**
     * Bids, to check that the credited student holds the winning bid.
     */
    private final AuctionBidRepository auctionBidRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ItemCreditOwner> resolve(String sourceReferenceId, String studentId) {
        if (sourceReferenceId == null || sourceReferenceId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = sourceReferenceId.trim();
        UUID reference;
        try {
            reference = UUID.fromString(trimmed);
        } catch (IllegalArgumentException notUuid) {
            return findOrderById(trimmed);
        }
        Optional<ItemCreditOwner> order = orderRepository.findByOrderRef(reference)
                .filter(found -> !Boolean.TRUE.equals(found.getDeleted()))
                .map(found -> new ItemCreditOwner.Order(found.getId(), found.getOrganizationId()));
        if (order.isPresent() || studentId == null || studentId.isBlank()) {
            return order;
        }
        String student = studentId.trim();
        Optional<ItemCreditOwner> contribution = goalContributionRepository
                .findByGoalRefAndStudentId(reference, student)
                .map(found -> new ItemCreditOwner.GoalContribution(found.getId(), found.getOrganizationId()));
        return contribution.isPresent() ? contribution : findAuctionWinner(reference, student);
    }

    /**
     * Resolves the auction whose id is the reference, only when the credited
     * student is the owner of its winning bid: every bidder shares the auction
     * id, so the student is what tells the winner from the rest.
     *
     * @param auctionId the reference read as an auction id
     * @param studentId the trimmed student of the credited item
     * @return the auction and its winning bid, or empty when the auction has
     *     no winner yet, does not exist, or was won by another student
     */
    private Optional<ItemCreditOwner> findAuctionWinner(UUID auctionId, String studentId) {
        Optional<AuctionEntity> auction = auctionRepository.findById(auctionId);
        if (auction.isEmpty()) {
            return findReEnteredWinner(auctionId, studentId);
        }
        return winnerOf(auction.get(), studentId);
    }

    /**
     * Resolves the reference read as the {@code order_id} of a re-entered
     * bid's hold: only a bid the student holds under that order id, and only
     * when it is the winning bid of its auction.
     *
     * @param holdOrderId the reference, not an auction id
     * @param studentId the trimmed student of the credited item
     * @return the auction and its winning bid, or empty when no such winning
     *     bid of the student exists
     */
    private Optional<ItemCreditOwner> findReEnteredWinner(UUID holdOrderId, String studentId) {
        return auctionBidRepository.findByHoldOrderIdAndStudentId(holdOrderId, studentId)
                .flatMap(bid -> auctionRepository.findById(bid.getAuctionId())
                        .filter(found -> bid.getId().equals(found.getWinnerBidId()))
                        .map(found -> new ItemCreditOwner.AuctionWinner(found.getId(), bid.getId(),
                                found.getOrganizationId())));
    }

    /**
     * Builds the winner owner when the student owns the winning bid.
     *
     * @param auction auction with a recorded winner, possibly none
     * @param studentId the trimmed student of the credited item
     * @return the auction and its winning bid, or empty
     */
    private Optional<ItemCreditOwner> winnerOf(AuctionEntity auction, String studentId) {
        Long winnerBidId = auction.getWinnerBidId();
        if (winnerBidId == null) {
            return Optional.empty();
        }
        return auctionBidRepository.findById(winnerBidId)
                .filter(bid -> studentId.equals(bid.getStudentId()))
                .map(bid -> new ItemCreditOwner.AuctionWinner(auction.getId(), winnerBidId,
                        auction.getOrganizationId()));
    }

    /**
     * Resolves the legacy numeric order id fallback. Soft-deleted orders are
     * excluded.
     *
     * @param reference the trimmed, non-UUID reference
     * @return the active order with that id, or empty when it is not numeric
     *     or not found
     */
    private Optional<ItemCreditOwner> findOrderById(String reference) {
        try {
            return orderRepository.findByIdAndDeletedFalse(Long.valueOf(reference))
                    .map(found -> new ItemCreditOwner.Order(found.getId(), found.getOrganizationId()));
        } catch (NumberFormatException notNumeric) {
            return Optional.empty();
        }
    }
}
