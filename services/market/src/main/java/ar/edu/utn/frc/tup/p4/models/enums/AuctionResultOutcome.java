package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * What an auction result means for the student who reads it
 * (US-8397 / Task-11468).
 */
public enum AuctionResultOutcome {

    /** The student's bid won the auction. */
    WON,

    /** The student bid and another bid won. */
    LOST
}
