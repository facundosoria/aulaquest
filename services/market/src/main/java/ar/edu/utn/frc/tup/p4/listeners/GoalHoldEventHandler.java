package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;

/**
 * Seam {@link AccountingHoldEventHandler} applies collective goal hold
 * results through (US-9472 T02, T04, T05; DEC-029), the goal counterpart of
 * {@code OrderHoldService}. It receives every hold answer correlated to a
 * {@code GOAL_CONTRIBUTION} command, and every uncorrelated expiry or
 * release resolved by the contribution's {@code holdId}. Called inside the
 * handler's transaction, right after the event is marked processed, so the
 * contribution's state change and the dedupe row commit together.
 *
 * <p>{@link GoalHoldEventHandlerImpl} applies the hold and increase results
 * under the goal lock (US-9473 T04): it confirms, gives the commitment back
 * or releases a late hold. An answer that does not match the contribution's
 * state is logged and ignored, never thrown, so the dedupe row commits.
 * Releases and expiries subtract the contribution and decrement
 * confirmed/committed amounts and contributor count on active
 * goals (US-9476 Task #9547; DEC-029 D21, D25).</p>
 */
public interface GoalHoldEventHandler {

    /**
     * Applies the answer to a contribution's {@code HOLD_CREATE_REQUESTED}
     * command: {@code HOLD_CREATED} confirms it (or releases it when the goal
     * is no longer {@code OPEN}, D25); {@code HOLD_REJECTED} uncommits it.
     *
     * @param contributionId the correlated goal contribution identifier
     * @param result the granted or rejected hold
     */
    void applyHoldResult(Long contributionId, BankHoldResultDto result);

    /**
     * Applies the answer to a {@code HOLD_INCREASE_REQUESTED} command:
     * {@code HOLD_INCREASED} confirms the increment (or releases the whole
     * hold of a failed or cancelled goal); {@code HOLD_REJECTED} keeps the
     * previous total and uncommits the increment.
     *
     * @param contributionId the correlated goal contribution identifier
     * @param result {@code HOLD_INCREASED} or the increase's {@code HOLD_REJECTED}
     */
    void applyIncreaseResult(Long contributionId, BankHoldIncreaseResultDto result);

    /**
     * Applies a {@code HOLD_RELEASED} of a contribution's hold: the answer to
     * a release command, or one with no {@code correlationId} after
     * Accounting deactivated the contributor's account (DEC-029 D21, T05).
     * Transitions the contribution to {@code RELEASED} and subtracts it
     * from the goal on active goals (US-9476 Task #9547).
     *
     * @param contributionId the correlated or {@code holdId}-resolved goal
     *     contribution identifier
     * @param holdId the released hold, as Accounting reports it
     */
    void applyHoldReleased(Long contributionId, String holdId);

    /**
     * Applies a {@code HOLD_EXPIRED} of a contribution's hold, correlated or,
     * as Accounting's expiry scheduler sends it, with no
     * {@code correlationId} (T05). Transitions the contribution to
     * {@code RELEASED} and subtracts it from the goal on active goals
     * (US-9476 Task #9547).
     *
     * @param contributionId the correlated or {@code holdId}-resolved goal
     *     contribution identifier
     * @param holdId the expired hold, as Accounting reports it
     */
    void applyHoldExpired(Long contributionId, String holdId);

    /**
     * Applies a {@code HOLD_REJECTED} answering a contribution's release
     * command when it only means that Accounting had already released the
     * hold (GitHub #357, Task #14266): reason {@code INVALID_HOLD_STATE} and
     * the goal {@code CANCELLED}. The contribution then ends {@code RELEASED},
     * as with a {@code HOLD_RELEASED}.
     *
     * @param contributionId the correlated contribution identifier
     * @param holdId the hold named by the rejection, or {@code null}
     * @param reason the rejection reason
     * @return {@code true} when the rejection was applied as a release (or the
     *     contribution was already released); {@code false} when it is a real
     *     rejection the caller must report
     */
    boolean applyReleaseRejected(Long contributionId, String holdId, String reason);
}
