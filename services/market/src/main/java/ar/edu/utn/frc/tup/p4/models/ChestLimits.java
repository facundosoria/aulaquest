package ar.edu.utn.frc.tup.p4.models;

/**
 * Technical anti-abuse limits of a chest request (US-12002 T02 QA review).
 * They are not business rules: DEC-032 sets no business maximum of prizes.
 */
public final class ChestLimits {

    /**
     * Maximum weight of one rarity; weights are relative, and four of them
     * can never overflow an {@code int} sum.
     */
    public static final int MAX_RARITY_WEIGHT = 1000;

    /**
     * Maximum prizes accepted in one request, so a single call cannot force
     * an unbounded number of offer lookups and inserts.
     */
    public static final int MAX_PRIZES = 100;

    /**
     * Maximum characters of the name search of the professor's list, counted
     * after trimming (US-14145): a name has at most 50, so a longer term never
     * matches, and the bound keeps the {@code LIKE} pattern short.
     */
    public static final int MAX_SEARCH_LENGTH = 100;

    /**
     * Maximum coins of one coins prize (DEC-031, DEC-035 H6): the same bound
     * as the price of an offer, since the professor owns the economy and the
     * warnings, not a business maximum, guard it.
     */
    public static final int MAX_COIN_PRIZE = 999_999;

    /**
     * Maximum XP of one XP prize (DEC-031, DEC-033): the same bound as a coins
     * prize, below the {@code MAX_XP_PER_EVENT} of 1 000 000 that Roadmap
     * accepts, so a valid prize never lands in {@code market.events.DLT}.
     */
    public static final int MAX_XP_PRIZE = 999_999;

    /**
     * Prevents instantiation of this constants holder.
     */
    private ChestLimits() {
    }
}
