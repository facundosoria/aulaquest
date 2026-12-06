package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Use a staff picker lists offers for ({@code purpose} of the management
 * listing, tpi-market#353): the listing keeps only the offers that use
 * would accept.
 */
public enum CatalogPurpose {

    /**
     * Item prize of a chest: an offer with a complete delivery
     * configuration, in any publication state, while the flags of its type
     * allow it (DEC-032).
     */
    CHEST_PRIZE,

    /** Reward of a collective goal: shields and per-exam boosts (D28). */
    GOAL_REWARD
}
