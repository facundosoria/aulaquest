package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.AuctionDrawRandomSource;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Secure server random source of the auction tie-break die (DEC-014): a
 * {@link SecureRandom} seeded by the platform, so no bidder can predict or
 * influence the draw.
 */
@Component
public class SecureAuctionDrawRandomSource implements AuctionDrawRandomSource {

    /** Platform secure generator; thread safe. */
    private final SecureRandom random;

    /** Creates the source with a platform seeded generator. */
    public SecureAuctionDrawRandomSource() {
        this.random = new SecureRandom();
    }

    /**
     * Rolls a die with {@code bound} faces.
     * @param bound number of faces, greater than zero
     * @return a value from {@code 0} (inclusive) to {@code bound} (exclusive)
     */
    @Override
    public int nextInt(int bound) {
        return random.nextInt(bound);
    }
}
