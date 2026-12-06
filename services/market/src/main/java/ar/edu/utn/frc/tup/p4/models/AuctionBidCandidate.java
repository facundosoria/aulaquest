package ar.edu.utn.frc.tup.p4.models;

import java.math.BigDecimal;

/**
 * A confirmed bid taking part in the winner resolution of an auction
 * (US #8397, Task #12132): only its saga id and its held amount matter, so
 * the resolution never sees the bidding student.
 *
 * @param bidId identifier of the bid ({@code auction_bids.id})
 * @param amount positive amount held for the bid
 */
public record AuctionBidCandidate(Long bidId, BigDecimal amount) {

    /**
     * Validates the candidate.
     * @param bidId identifier of the bid
     * @param amount positive amount held for the bid
     */
    public AuctionBidCandidate {
        if (bidId == null) {
            throw new IllegalArgumentException("A bid candidate requires its bid id");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("A bid candidate amount must be positive");
        }
    }
}
