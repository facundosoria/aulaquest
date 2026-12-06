package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Warnings about a chest configuration. They never block saving: the economy
 * of the market is the professor's responsibility (DEC-031, DEC-032).
 */
public enum ChestWarningCode {

    /**
     * A prize is worth more coins than the chest price.
     */
    PRIZE_WORTH_MORE_THAN_CHEST,

    /**
     * On average the chest returns more value than it charges.
     */
    AVERAGE_RETURN_ABOVE_PRICE,

    /**
     * A life prize is lost by a student already at the life cap (DEC-007).
     */
    LIFE_PRIZE_AT_CAP,

    /**
     * A rarity has weight but no prizes, so it takes no part in the draw.
     */
    EMPTY_RARITY_WITH_WEIGHT,

    /**
     * A prize belongs to a rarity with weight 0, so it can never be drawn.
     */
    PRIZE_CANNOT_BE_DRAWN,

    /**
     * The source offer is sold out; the chest keeps delivering the prize
     * because the draw never consumes stock (DEC-032).
     */
    OFFER_SOLD_OUT
}
