package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Optional;

/**
 * Stable public state of an auction result (US-8397 / Task-11468). It groups
 * the internal lifecycle states so clients do not depend on the settlement
 * steps: the four closing steps are one {@link #CLOSING} state.
 */
public enum AuctionResultState {

    /** The auction is open and bidding goes on. */
    OPEN,

    /** The auction ended and its winner is being settled. */
    CLOSING,

    /** The auction ended without confirmed bids. */
    DESERTED,

    /** The auction was cancelled. */
    CANCELLED,

    /** The settlement failed and waits for an administrator. */
    SETTLEMENT_FAILED,

    /** The settlement finished. */
    COMPLETE;

    /**
     * Maps the lifecycle state to the public one.
     *
     * @param status lifecycle state of the auction
     * @return the public state, empty while the auction is in preparation
     */
    public static Optional<AuctionResultState> from(AuctionStatus status) {
        AuctionResultState mapped = switch (status) {
            case DRAFT, SCHEDULED -> null;
            case OPEN -> OPEN;
            case MARKED_DESERTED -> DESERTED;
            case CANCELLED -> CANCELLED;
            case EVALUATING_WINNER, CONFIRMING_LEDGER, CREDITING_ITEM, RELEASING_LOSERS -> CLOSING;
            case FAILED_SETTLEMENT -> SETTLEMENT_FAILED;
            case CLOSED -> COMPLETE;
        };
        return Optional.ofNullable(mapped);
    }
}
