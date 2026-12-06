package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Decisions an administrator can take on an auction whose settlement failed
 * (US #8397, Task #8419; decision D2.4).
 */
public enum AuctionSettlementAdminActionType {

    /** Renew the attempt budget of the failed steps so they are sent once more. */
    RETRY,

    /** Deliver no item and release every remaining hold, the winner's included. */
    CANCEL
}
