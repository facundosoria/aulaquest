package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Enumeration of supported item types in the catalog.
 */
public enum ItemType {

    /**
     * Defensive shield absorbing failed challenge attempts.
     */
    SHIELD,

    /**
     * Boost multiplying experience points (XP) gained.
     */
    BOOST_XP,

    /**
     * Boost multiplying coin rewards earned.
     */
    BOOST_COINS,

    /**
     * Potion restoring additional student life attempts.
     */
    LIFE,

    /**
     * Fixed package of AI credits for assistant queries.
     */
    AI_CREDITS,

    /**
     * Cosmetic skin of the practical-challenge robot; delivered on confirmation
     * with no Accounting item and no event (the equipped skin lives in Roadmap).
     */
    ROBOT_SKIN
}
