package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.services.AuctionDrawRandomSource;
import ar.edu.utn.frc.tup.p4.services.AuctionTieBreakRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Tie-break in force (DEC-014): an auditable die rolled by the server with
 * one face per tied bid. The face is the drawn value persisted as evidence;
 * with the candidates stored in ascending bid id order it names the winner
 * without ambiguity.
 */
@Component
@RequiredArgsConstructor
public class ServerDieTieBreakRule implements AuctionTieBreakRule {

    /** Name persisted with every draw of this rule. */
    public static final String RULE_NAME = "SERVER_DIE_DEC_014";

    /** Secure server random source of the die. */
    private final AuctionDrawRandomSource random;

    /**
     * Name stored with every draw as its evidence.
     * @return {@value #RULE_NAME}
     */
    @Override
    public String name() {
        return RULE_NAME;
    }

    /**
     * Rolls one face per tied bid.
     * @param tied two or more tied candidates, ordered by ascending bid id
     * @return zero-based position of the winner in {@code tied}
     */
    @Override
    public int draw(List<AuctionBidCandidate> tied) {
        if (tied == null || tied.size() < 2) {
            throw new IllegalArgumentException("A tie-break draw needs at least two tied bids");
        }
        int face = random.nextInt(tied.size());
        if (face < 0 || face >= tied.size()) {
            throw new IllegalStateException("The tie-break die rolled a face outside the tied bids");
        }
        return face;
    }
}
