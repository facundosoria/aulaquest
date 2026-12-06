package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Visibility modes of an auction; phase is derived separately from time by
 * {@code AuctionPhasePolicy}.
 */
public enum AuctionMode {

    /** Public bidding followed by the configured final blind phase. */
    VISIBLE,

    /** Blind bidding throughout the auction. */
    BLIND
}
