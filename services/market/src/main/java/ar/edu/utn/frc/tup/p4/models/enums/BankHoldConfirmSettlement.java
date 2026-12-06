package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Optional {@code settlement} of a {@code HOLD_CONFIRM_REQUESTED} on an
 * {@code AUCTION_BID} hold (tpi-accounting#453, AsyncAPI 2.25.0). It only
 * picks the debit type Accounting books; the amount and the hold flow do
 * not change. Accounting rejects any other value with
 * {@code MALFORMED_COMMAND}.
 */
public enum BankHoldConfirmSettlement {

    /** The winner's charge, booked as {@code AUCTION_WIN_DEBIT}. */
    AUCTION_WON,

    /**
     * A losing bid charged by a {@code losing_bids_pay} auction (DEC-048),
     * booked as {@code AUCTION_LOSING_BID_DEBIT}.
     */
    AUCTION_LOST
}
