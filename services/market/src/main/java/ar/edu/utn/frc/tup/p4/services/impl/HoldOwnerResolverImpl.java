package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.HoldOwnerResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Implementation of {@link HoldOwnerResolver} (US-9472 T05) over the persisted
 * {@code holdId} of orders, goal contributions and auction bids (US-11436
 * T04). The id is unique across them; a {@code holdId} held by two different
 * rows is ambiguous and rejected instead of picking one, because the owner
 * decides the organization the event is processed under. Runs outside any
 * transaction, before the hold event handler opens its own (KD9).
 */
@Service
@RequiredArgsConstructor
public class HoldOwnerResolverImpl implements HoldOwnerResolver {

    /**
     * A holdId belongs to one row at most.
     */
    private static final int MAX_OWNERS = 1;

    /**
     * Orders, looked up first.
     */
    private final OrderRepository orderRepository;

    /**
     * Goal contributions, looked up when no order holds the hold.
     */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * Auction bids, looked up when neither an order nor a goal contribution
     * holds the hold (US-11436 T04).
     */
    private final AuctionBidRepository auctionBidRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<HoldOwner> resolve(String holdId) {
        if (holdId == null || holdId.isBlank()) {
            return Optional.empty();
        }
        List<HoldOwner> owners = new ArrayList<>(1);
        orderRepository.findByHoldId(holdId)
                .ifPresent(found -> owners.add(new HoldOwner.Order(found.getId(), found.getOrganizationId())));
        goalContributionRepository.findByHoldId(holdId)
                .ifPresent(found -> owners.add(
                        new HoldOwner.GoalContribution(found.getId(), found.getOrganizationId())));
        auctionBidRepository.findByHoldId(holdId)
                .ifPresent(found -> owners.add(new HoldOwner.AuctionBid(found.getId(), found.getOrganizationId())));
        if (owners.size() > MAX_OWNERS) {
            throw new MalformedEventException("Ambiguous holdId: held by " + owners.size() + " different rows");
        }
        return owners.stream().findFirst();
    }
}
