package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;

/**
 * Orchestrates saga step 1: requesting the coin hold from Accounting for a
 * persisted order and applying its answer.
 *
 * <p>Supports both asynchronous Kafka messaging and synchronous HTTP/mock
 * transports (configured via {@code market.holds.orders.transport}):</p>
 * <ul>
 *   <li><b>Kafka:</b> transitions the order {@code CREATED -> HOLD_REQUESTED}
 *       and writes {@code HOLD_CREATE_REQUESTED} to the outbox in the same
 *       transaction. The answer arrives asynchronously and is handled via
 *       {@link #applyHoldGranted} or {@link #applyHoldResult}.</li>
 *   <li><b>Synchronous (HTTP / Mock):</b> transitions and commits
 *       {@code HOLD_REQUESTED}, then calls Accounting with no active database
 *       transaction. On success, it delegates to {@link #applyHoldGranted};
 *       on rejection, to {@link #applyHoldResult}; and on network failure or
 *       timeout ({@code UNKNOWN}), it leaves the order in {@code HOLD_REQUESTED}
 *       to be reconciled by {@link HoldRequestTimeoutService}.</li>
 * </ul>
 *
 * <p>Every method that ends an order rejected, expired or cancelled also
 * releases its reserved stock unit and writes the {@code PURCHASE_FAILED}
 * notice, in the same transaction.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface OrderHoldService {

    /**
     * Default direct-purchase hold TTL, in seconds, matching the default of
     * {@code market.holds.direct-purchase.default-ttl-seconds} used only as
     * the legacy null-expiry fallback when an order row has no
     * {@code holdExpiresAt}.
     */
    int HOLD_TTL_SECONDS = 300;

    /**
     * Transitions the order {@code CREATED -> HOLD_REQUESTED} and initiates
     * hold creation according to the active transport (Kafka outbox or
     * synchronous HTTP/mock call outside of an active database transaction).
     *
     * @param orderId persisted order identifier, already at {@code CREATED}
     */
    void requestHold(Long orderId);

    /**
     * Applies a Banco hold result to the order, guarded and idempotent
     * (HD4): a missing order or one not currently at {@code HOLD_REQUESTED}
     * is ignored and logged, never thrown.
     *
     * @param orderId persisted order identifier
     * @param result Banco's answer: {@code Granted} or {@code Rejected}
     */
    void applyHoldResult(Long orderId, BankHoldResultDto result);

    /**
     * Applies a granted hold outcome to the order and triggers item provisioning
     * (Saga step 2), shared by the asynchronous event handler and the synchronous
     * transport.
     *
     * @param orderId persisted order identifier
     * @param correlationId originating command correlation identifier, or {@code null}
     * @param holdId identifier of the hold issued by Accounting
     * @param expiresAt instant the hold expires if not confirmed
     */
    void applyHoldGranted(Long orderId, String correlationId, String holdId, java.time.Instant expiresAt);

    /**
     * Expires the hold when Banco did not answer within the call's bound
     * (HD7). Same guard as {@link #applyHoldResult} (HD4): a missing order
     * or one not currently at {@code HOLD_REQUESTED} is ignored and logged.
     *
     * @param orderId persisted order identifier
     */
    void expireHold(Long orderId);

    /**
     * Expires a granted hold that lapsed before item provisioning ever
     * started (change 4, proposal §1/§2): the reconciliation scheduler's
     * entry point, distinct from {@link #expireHold} because it guards
     * {@code HOLD_GRANTED} instead of {@code HOLD_REQUESTED}. Guarded and
     * idempotent, mirroring {@link #expireHold}'s HD4 pattern: a missing
     * order or one not currently at {@code HOLD_GRANTED} is ignored and
     * logged, never thrown.
     *
     * @param orderId persisted order identifier
     */
    void expireGrantedHold(Long orderId);

    /**
     * Applies an authoritative Accounting expiry event. Pre-delivery holds
     * expire; active item purchases compensate without another hold release.
     *
     * @param orderId persisted order identifier
     */
    void applyHoldExpired(Long orderId);

    /**
     * Cancels or expires an order whose hold was released by Accounting
     * (e.g. account deactivated, course archived, or release event).
     * Guarded and idempotent: expires orders at {@code HOLD_GRANTED},
     * compensates active item purchases without a query or another hold
     * release. LIFE retains its existing behavior. Terminal orders no-op.
     *
     * @param orderId persisted order identifier
     */
    void cancelReleasedHold(Long orderId);
}
