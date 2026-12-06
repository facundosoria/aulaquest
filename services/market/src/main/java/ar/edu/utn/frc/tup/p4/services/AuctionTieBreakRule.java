package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;

import java.util.List;

/**
 * Rule that picks one bid among the bids tied at the top amount of an auction
 * (US #8397, Task #12132). The rule in force is the auditable server die of
 * DEC-014; the tie-break decision is still open (Q-025), so replacing it must
 * only take another implementation of this interface.
 */
public interface AuctionTieBreakRule {

    /**
     * Name stored with every draw as its evidence, so an audit knows which
     * rule produced the winner.
     * @return stable rule name, at most 40 characters
     */
    String name();

    /**
     * Draws the winner among the tied bids.
     * @param tied two or more tied candidates, ordered by ascending bid id
     * @return drawn value: the zero-based position of the winner in {@code tied}
     */
    int draw(List<AuctionBidCandidate> tied);
}
