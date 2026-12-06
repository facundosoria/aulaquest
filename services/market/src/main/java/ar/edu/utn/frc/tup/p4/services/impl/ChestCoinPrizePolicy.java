package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Gate for coins prizes in chests (DEC-034, DEC-035 H6). Accounting credits
 * them with a new movement, so while {@code market.chests.coin-prizes.enabled}
 * is off a professor cannot add a coins prize: a chest that sold one would
 * charge the student and the coins would never arrive. A chest that already
 * has one cannot be bought either ({@link ChestOrderPlacer}) until the flag
 * is on again.
 */
@Component
public class ChestCoinPrizePolicy {

    /**
     * Whether coins prizes are enabled.
     */
    private final boolean enabled;

    /**
     * Constructs the policy.
     *
     * @param coinPrizesEnabled value of {@code market.chests.coin-prizes.enabled}
     */
    public ChestCoinPrizePolicy(@Value("${market.chests.coin-prizes.enabled}") boolean coinPrizesEnabled) {
        this.enabled = coinPrizesEnabled;
    }

    /**
     * Tells whether a professor can add coins prizes to a chest.
     *
     * @return {@code true} when the flag is on
     */
    public boolean allowsCoinPrizes() {
        return enabled;
    }
}
