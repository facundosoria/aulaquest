package ar.edu.utn.frc.tup.p4.models;

/**
 * Business limits for newly supplied catalog offer values, independent of
 * storage capacity so existing offers remain readable and editable.
 */
public final class CatalogOfferLimits {

    /**
     * Maximum length of a name supplied on publication or rename, without trimming.
     */
    public static final int MAX_NAME_LENGTH = 50;

    /**
     * Most failed attempts one shield absorbs (tpi-market#450, as the front).
     */
    public static final int MAX_CHARGES = 99;

    /**
     * Most lives one life item restores (tpi-market#450, as the front).
     */
    public static final int MAX_LIVES_GRANTED = 10;

    /**
     * Longest a TTL boost lasts, in minutes: 14 days, as an auction.
     */
    public static final int MAX_BOOST_DURATION_MINUTES = 20_160;

    /**
     * Most exam attempts a per-exam boost covers (tpi-market#450).
     */
    public static final int MAX_ATTEMPTS = 99;

    /**
     * Highest boost multiplier, as text for {@code @DecimalMax}.
     */
    public static final String MAX_MULTIPLIER = "10.00";

    /**
     * Prevents instantiation of this constants holder.
     */
    private CatalogOfferLimits() {
    }
}
