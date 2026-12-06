package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Gate for XP prizes in chests (DEC-033, DEC-035 H6). Roadmap credits them as
 * a new XP source ({@code MARKET_CHEST}), so while
 * {@code market.chests.xp-prizes.enabled} is off a professor cannot add an XP
 * prize: a chest that sold one would charge the student and the XP would
 * never arrive. A chest that already has one cannot be bought either
 * ({@link ChestOrderPlacer}) until the flag is on again.
 */
@Component
public class ChestXpPrizePolicy {

    /**
     * Whether XP prizes are enabled.
     */
    private final boolean enabled;

    /**
     * Constructs the policy.
     *
     * @param xpPrizesEnabled value of {@code market.chests.xp-prizes.enabled}
     */
    public ChestXpPrizePolicy(@Value("${market.chests.xp-prizes.enabled}") boolean xpPrizesEnabled) {
        this.enabled = xpPrizesEnabled;
    }

    /**
     * Tells whether a professor can add XP prizes to a chest.
     *
     * @return {@code true} when the flag is on
     */
    public boolean allowsXpPrizes() {
        return enabled;
    }
}
