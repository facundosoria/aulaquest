package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;

import java.util.UUID;

/**
 * Seam {@link AccountingHoldEventHandler} applies auction bid hold answers
 * through (US #11436, DEC-038), the bid counterpart of
 * {@link GoalHoldEventHandler}. It receives every hold answer correlated to an
 * {@code AUCTION_BID} command and every uncorrelated expiry or release
 * resolved by the bid's {@code holdId}, inside the handler's transaction.
 *
 * <p>{@link AuctionBidHoldEventHandlerImpl} only records each answer: applying
 * them to the bid belongs to the bidding task (#8412). Implementations must
 * log and ignore an answer that does not match the bid's state, never throw,
 * so the caller's dedupe row commits.</p>
 */
public interface AuctionBidHoldEventHandler {

    /**
     * Applies the answer to a bid's {@code HOLD_CREATE_REQUESTED} command.
     *
     * @param bidId the correlated auction bid identifier
     * @param result the granted or rejected hold
     */
    void applyHoldResult(Long bidId, BankHoldResultDto result);

    /**
     * Applies the answer to a bid's {@code HOLD_INCREASE_REQUESTED} command.
     *
     * @param bidId the correlated auction bid identifier
     * @param result {@code HOLD_INCREASED} or the increase's {@code HOLD_REJECTED}
     */
    void applyIncreaseResult(Long bidId, BankHoldIncreaseResultDto result);

    /**
     * Applies the answer to a bid's {@code HOLD_CONFIRM_REQUESTED} command:
     * the winner's charge or, when the losing bids pay (DEC-048), a loser's.
     * It runs after the answer was applied to the settlement steps.
     *
     * @param organizationId the organization the answer is processed under
     * @param bidId the correlated auction bid identifier
     * @param result the confirmed debit or the confirmation failure
     */
    void applyConfirmResult(UUID organizationId, Long bidId, BankHoldConfirmResultDto result);

    /**
     * Applies a {@code HOLD_RELEASED} of a bid's hold, correlated to a release
     * command or resolved by its {@code holdId}.
     *
     * @param bidId the correlated or {@code holdId}-resolved bid identifier
     * @param holdId the released hold, as Accounting reports it
     */
    void applyHoldReleased(Long bidId, String holdId);

    /**
     * Applies a {@code HOLD_EXPIRED} of a bid's hold, correlated or resolved
     * by its {@code holdId}.
     *
     * @param bidId the correlated or {@code holdId}-resolved bid identifier
     * @param holdId the expired hold, as Accounting reports it
     */
    void applyHoldExpired(Long bidId, String holdId);

    /**
     * Applies a {@code HOLD_REJECTED} answering a bid's release command when
     * it only means that Accounting had already released the hold (GitHub
     * #357, Task #14266): reason {@code INVALID_HOLD_STATE} and the auction
     * {@code CANCELLED}. The bid then ends {@code RELEASED}, as with a
     * {@code HOLD_RELEASED}.
     *
     * @param bidId the correlated auction bid identifier
     * @param holdId the hold named by the rejection, or {@code null}
     * @param reason the rejection reason
     * @return {@code true} when the rejection was applied as a release (or the
     *     bid was already released); {@code false} when it is a real rejection
     *     the caller must report
     */
    boolean applyReleaseRejected(Long bidId, String holdId, String reason);
}
